package io.github.jmatheusmuniz.ledger.wallet;

import com.zaxxer.hikari.HikariDataSource;
import io.github.jmatheusmuniz.ledger.TestcontainersConfiguration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("benchmark")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.hikari.maximum-pool-size=32",
                "spring.datasource.hikari.connection-timeout=60000",
                "app.rate-limit.auth-max-requests=1000",
                "app.audit.reconciliation-min-interval-seconds=0"
        }
)
@Import(TestcontainersConfiguration.class)
class HttpConcurrencyBenchmarkTest {

    private static final int ACCOUNT_COUNT = 20;
    private static final long INITIAL_BALANCE_CENTS = 100_000L;
    private static final long EXPECTED_CUSTOMER_TOTAL_CENTS = ACCOUNT_COUNT * INITIAL_BALANCE_CENTS;
    private static final int NAIVE_MAX_IN_FLIGHT = 16;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private TransferService transferService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private HikariDataSource dataSource;

    @Test
    void runsNaiveBaselineAndConcurrentHttpProofAndWritesReport() throws Exception {
        int uniqueTransfers = intProp("benchmark.transfers", 10_000);
        int duplicatePercent = intProp("benchmark.duplicatePercent", 10);
        int maxInFlight = intProp("benchmark.maxInFlight", 200);
        long seed = longProp("benchmark.seed", 42L);
        int naiveRequests = intProp("benchmark.naiveRequests", 500);
        Path outputPath = Path.of(System.getProperty("benchmark.output", "../reports/concurrency/report.json"));
        String commitSha = resolveMeta("benchmark.commitSha", "GITHUB_SHA", "local");
        String branch = resolveMeta("benchmark.branch", "GITHUB_REF_NAME", "local");

        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        String baseUrl = "http://127.0.0.1:" + port;

        // Phase B runs before Phase A so naive baseline deadlocks cannot leak into pg_stat_database.deadlocks.
        resetDatabase();
        jdbc.sql("insert into account (kind) values ('ISSUER')").update();

        List<UserSession> users = new ArrayList<>(ACCOUNT_COUNT);
        for (int i = 0; i < ACCOUNT_COUNT; i++) {
            users.add(registerBenchUser(client, baseUrl, i));
        }

        List<HttpTransferSpec> specs = generateHttpRequests(users, uniqueTransfers, duplicatePercent, seed);
        int duplicateRetries = specs.size() - uniqueTransfers;
        long[] latenciesMicros = new long[specs.size()];

        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger replayed = new AtomicInteger();
        AtomicInteger insufficientFunds = new AtomicInteger();
        AtomicInteger unexpectedErrors = new AtomicInteger();
        ConcurrentLinkedQueue<String> errorSamples = new ConcurrentLinkedQueue<>();
        Semaphore semaphore = new Semaphore(maxInFlight);

        long deadlocksBefore = queryDatabaseDeadlocks(false);
        long startNanos = System.nanoTime();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int idx = 0; idx < specs.size(); idx++) {
                final int slot = idx;
                final HttpTransferSpec spec = specs.get(idx);
                executor.submit(() -> {
                    try {
                        semaphore.acquire();
                        long reqStart = System.nanoTime();
                        try {
                            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/transfers"))
                                    .timeout(Duration.ofSeconds(60))
                                    .header("Content-Type", "application/json")
                                    .header("Cookie", spec.from().cookieHeader())
                                    .header("X-XSRF-TOKEN", spec.from().xsrfToken())
                                    .header("Idempotency-Key", spec.idempotencyKey().toString())
                                    .POST(HttpRequest.BodyPublishers.ofString(spec.jsonBody(), StandardCharsets.UTF_8))
                                    .build();
                            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

                            int status = res.statusCode();
                            String replayedHeader = res.headers().firstValue("Idempotent-Replayed").orElse("");
                            String body = res.body() == null ? "" : res.body();
                            if (status == 201) {
                                succeeded.incrementAndGet();
                            } else if (status == 200 && "true".equalsIgnoreCase(replayedHeader)) {
                                replayed.incrementAndGet();
                            } else if (status == 422 && body.toLowerCase(Locale.ROOT).contains("insufficient funds")) {
                                insufficientFunds.incrementAndGet();
                            } else {
                                unexpectedErrors.incrementAndGet();
                                if (errorSamples.size() < 5) {
                                    errorSamples.add("HTTP " + status + ": " + body.replaceAll("\\s+", " ").trim());
                                }
                            }
                        } finally {
                            latenciesMicros[slot] = TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - reqStart);
                            semaphore.release();
                        }
                    } catch (Throwable ex) {
                        unexpectedErrors.incrementAndGet();
                        if (errorSamples.size() < 5) {
                            errorSamples.add(ex.getClass().getSimpleName() + ": " + ex.getMessage());
                        }
                    }
                });
            }
        }
        long elapsedMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));

        LedgerCheck check = checkLedgerInvariants();
        boolean auditHealthy = fetchAuditHealthy(client, baseUrl, errorSamples);
        long deadlocksAfter = queryDatabaseDeadlocks(true);
        long deadlocks = Math.max(0L, deadlocksAfter - deadlocksBefore);

        // Phase A: intentionally broken naive baseline (does not fail the suite).
        NaiveResult naive = runNaiveBaseline(naiveRequests, seed);

        int outcomeSum = succeeded.get() + replayed.get() + insufficientFunds.get();

        Arrays.sort(latenciesMicros);
        double p50 = round2(percentileMicros(latenciesMicros, 0.50) / 1000.0);
        double p95 = round2(percentileMicros(latenciesMicros, 0.95) / 1000.0);
        double p99 = round2(percentileMicros(latenciesMicros, 0.99) / 1000.0);
        double maxMs = round2(latenciesMicros[latenciesMicros.length - 1] / 1000.0);
        double rps = round2((specs.size() * 1000.0) / elapsedMs);

        List<Map<String, Object>> invariants = List.of(
                invariant("customer_total", "Soma dos clientes",
                        formatBrl(EXPECTED_CUSTOMER_TOTAL_CENTS), formatBrl(check.customerTotalCents()),
                        check.customerTotalCents() == EXPECTED_CUSTOMER_TOTAL_CENTS),
                invariant("global_zero_sum", "Soma geral com a emissora",
                        "R$ 0,00", formatBrl(check.globalTotalCents()),
                        check.globalTotalCents() == 0L),
                invariant("account_balance_match", "Contas com saldo divergente dos lançamentos",
                        "0", String.valueOf(check.mismatchedAccounts()),
                        check.mismatchedAccounts() == 0),
                invariant("balanced_transactions", "Transações desbalanceadas",
                        "0", String.valueOf(check.unbalancedTransactions()),
                        check.unbalancedTransactions() == 0),
                invariant("statement_running_balance", "Divergências de saldo corrido no extrato",
                        "0", String.valueOf(check.statementMismatches()),
                        check.statementMismatches() == 0),
                invariant("non_negative_customers", "Clientes com saldo negativo",
                        "0", String.valueOf(check.negativeCustomers()),
                        check.negativeCustomers() == 0),
                invariant("idempotency_uniqueness", "Chaves duplicadas ou sem vínculo (transferências)",
                        "0 / 0 (" + succeeded.get() + ")",
                        check.duplicateKeyTransactions() + " / " + check.unlinkedKeys() + " (" + check.transferTransactionCount() + ")",
                        check.duplicateKeyTransactions() == 0
                                && check.unlinkedKeys() == 0
                                && check.transferTransactionCount() == succeeded.get()),
                invariant("http_outcomes_and_audit", "Reconciliação HTTP (feitas + repetidas + sem saldo), deadlocks e auditoria",
                        specs.size() + " | 0 deadlocks | 0 erros | audit=ok",
                        outcomeSum + " | " + deadlocks + " deadlocks | " + unexpectedErrors.get() + " erros | audit=" + (auditHealthy ? "ok" : "fail"),
                        outcomeSum == specs.size()
                                && deadlocks == 0L
                                && unexpectedErrors.get() == 0
                                && auditHealthy)
        );
        boolean invariantsPassed = invariants.stream().allMatch(m -> Boolean.TRUE.equals(m.get("passed")));

        String pgVersion = jdbc.sql("select current_setting('server_version')").query(String.class).single();

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("schemaVersion", 1);
        report.put("generatedAt", Instant.now().toString());
        report.put("commitSha", commitSha);
        report.put("branch", branch);
        report.put("environment", Map.of(
                "os", System.getProperty("os.name") + " " + System.getProperty("os.arch"),
                "cpus", Runtime.getRuntime().availableProcessors(),
                "javaVersion", System.getProperty("java.version"),
                "postgresVersion", pgVersion
        ));

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("accounts", ACCOUNT_COUNT);
        config.put("initialBalanceCents", INITIAL_BALANCE_CENTS);
        config.put("expectedCustomerTotalCents", EXPECTED_CUSTOMER_TOTAL_CENTS);
        config.put("uniqueTransfers", uniqueTransfers);
        config.put("duplicatePercent", duplicatePercent);
        config.put("duplicateRetries", duplicateRetries);
        config.put("totalSentRequests", specs.size());
        config.put("maxInFlight", maxInFlight);
        config.put("seed", seed);
        report.put("config", config);

        Map<String, Object> naiveMap = new LinkedHashMap<>();
        naiveMap.put("requests", naive.requests());
        naiveMap.put("maxInFlight", NAIVE_MAX_IN_FLIGHT);
        naiveMap.put("seed", seed);
        naiveMap.put("succeeded", naive.succeeded());
        naiveMap.put("insufficientFunds", naive.insufficientFunds());
        naiveMap.put("deadlocks", naive.deadlocks());
        naiveMap.put("otherErrors", naive.otherErrors());
        naiveMap.put("customerTotalCents", naive.customerTotalCents());
        naiveMap.put("expectedCustomerTotalCents", EXPECTED_CUSTOMER_TOTAL_CENTS);
        naiveMap.put("diffCents", naive.customerTotalCents() - EXPECTED_CUSTOMER_TOTAL_CENTS);
        naiveMap.put("globalTotalCents", naive.globalTotalCents());
        naiveMap.put("mismatchedAccounts", naive.mismatchedAccounts());
        naiveMap.put("elapsedMs", naive.elapsedMs());
        naiveMap.put("brokeInvariant", naive.brokeInvariant());
        report.put("naive", naiveMap);

        Map<String, Object> ordered = new LinkedHashMap<>();
        ordered.put("totalSentRequests", specs.size());
        ordered.put("succeeded", succeeded.get());
        ordered.put("replayed", replayed.get());
        ordered.put("insufficientFunds", insufficientFunds.get());
        ordered.put("deadlocks", deadlocks);
        ordered.put("unexpectedErrors", unexpectedErrors.get());
        ordered.put("errorSamples", new ArrayList<>(errorSamples));
        ordered.put("customerTotalCents", check.customerTotalCents());
        ordered.put("globalTotalCents", check.globalTotalCents());
        ordered.put("mismatchedAccounts", check.mismatchedAccounts());
        ordered.put("unbalancedTransactions", check.unbalancedTransactions());
        ordered.put("statementMismatches", check.statementMismatches());
        ordered.put("negativeCustomers", check.negativeCustomers());
        ordered.put("duplicateKeyTransactions", check.duplicateKeyTransactions());
        ordered.put("unlinkedKeys", check.unlinkedKeys());
        ordered.put("transferTransactionCount", check.transferTransactionCount());
        ordered.put("auditHealthy", auditHealthy);
        ordered.put("elapsedMs", elapsedMs);
        ordered.put("requestsPerSecond", rps);
        ordered.put("latencyMs", Map.of("p50", p50, "p95", p95, "p99", p99, "max", maxMs));
        ordered.put("invariantsPassed", invariantsPassed);
        ordered.put("invariants", invariants);
        report.put("orderedHttp", ordered);

        // Always persist report.json before assertions so CI can inspect diagnostics on failure.
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(report);
        Files.writeString(outputPath, json, StandardCharsets.UTF_8);

        System.out.printf(
                "BENCHMARK_REPORT path=%s totalSent=%d succeeded=%d replayed=%d insufficient=%d "
                        + "deadlocks=%d unexpected=%d elapsedMs=%d rps=%.2f p50=%.2f p95=%.2f p99=%.2f "
                        + "naiveDiffCents=%d naiveDeadlocks=%d invariantsPassed=%s%n",
                outputPath.toAbsolutePath(), specs.size(), succeeded.get(), replayed.get(),
                insufficientFunds.get(), deadlocks, unexpectedErrors.get(), elapsedMs, rps,
                p50, p95, p99, naive.customerTotalCents() - EXPECTED_CUSTOMER_TOTAL_CENTS,
                naive.deadlocks(), invariantsPassed
        );

        assertEquals(EXPECTED_CUSTOMER_TOTAL_CENTS, check.customerTotalCents());
        assertEquals(0L, check.globalTotalCents());
        assertEquals(0, check.mismatchedAccounts());
        assertEquals(0, check.unbalancedTransactions());
        assertEquals(0, check.statementMismatches());
        assertEquals(0, check.negativeCustomers());
        assertEquals(0, check.duplicateKeyTransactions());
        assertEquals(0, check.unlinkedKeys());
        assertEquals(succeeded.get(), check.transferTransactionCount());
        assertEquals(specs.size(), outcomeSum);
        assertEquals(0L, deadlocks);
        assertEquals(0, unexpectedErrors.get(), () -> "Unexpected errors: " + errorSamples);
        assertTrue(auditHealthy, "GET /api/audit/summary must report healthy=true");
    }

    private NaiveResult runNaiveBaseline(int requestCount, long seed) throws InterruptedException {
        resetDatabase();
        long issuerId = jdbc.sql("insert into account (kind) values ('ISSUER') returning id")
                .query(Long.class).single();
        List<Long> accountIds = new ArrayList<>(ACCOUNT_COUNT);
        for (int i = 0; i < ACCOUNT_COUNT; i++) {
            UUID userId = jdbc.sql("insert into app_user (handle, display_name) values (:h, :n) returning id")
                    .param("h", "naive_" + i)
                    .param("n", "Naive " + i)
                    .query(UUID.class).single();
            long accountId = jdbc.sql("insert into account (user_id, kind) values (:u, 'CUSTOMER') returning id")
                    .param("u", userId)
                    .query(Long.class).single();
            accountIds.add(accountId);
            transferService.issueInitialCredit(
                    issuerId, accountId, Money.ofCents(INITIAL_BALANCE_CENTS), "initial credit");
        }

        Random random = new Random(seed);
        List<long[]> transfers = new ArrayList<>(requestCount);
        for (int i = 0; i < requestCount; i++) {
            int fromIdx = random.nextInt(accountIds.size());
            int toIdx;
            do {
                toIdx = random.nextInt(accountIds.size());
            } while (toIdx == fromIdx);
            long amountCents = 100L + random.nextInt(19_901);
            transfers.add(new long[]{accountIds.get(fromIdx), accountIds.get(toIdx), amountCents});
        }

        NaiveTransferService naive = new NaiveTransferService(jdbc, tx);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger insufficientFunds = new AtomicInteger();
        AtomicInteger deadlocks = new AtomicInteger();
        AtomicInteger otherErrors = new AtomicInteger();
        Semaphore semaphore = new Semaphore(NAIVE_MAX_IN_FLIGHT);

        long startNanos = System.nanoTime();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (long[] transfer : transfers) {
                executor.submit(() -> {
                    try {
                        semaphore.acquire();
                        try {
                            naive.transfer(transfer[0], transfer[1], transfer[2], "naive");
                            succeeded.incrementAndGet();
                        } finally {
                            semaphore.release();
                        }
                    } catch (IllegalStateException ex) {
                        insufficientFunds.incrementAndGet();
                    } catch (Throwable ex) {
                        if (hasSqlState(ex, "40P01")) {
                            deadlocks.incrementAndGet();
                        } else {
                            otherErrors.incrementAndGet();
                        }
                    }
                });
            }
        }
        long elapsedMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
        long customerTotal = jdbc.sql(
                        "select coalesce(sum(balance_cents), 0) from account where kind = 'CUSTOMER'")
                .query(Long.class).single();
        long globalTotal = jdbc.sql("select coalesce(sum(balance_cents), 0) from account")
                .query(Long.class).single();
        int mismatched = jdbc.sql("""
                select count(*) from account a
                 where a.balance_cents <> (
                   select coalesce(sum(e.amount_cents), 0)
                     from ledger_entry e
                    where e.account_id = a.id
                 )
                """).query(Integer.class).single();
        boolean broke = customerTotal != EXPECTED_CUSTOMER_TOTAL_CENTS
                || globalTotal != 0L
                || mismatched > 0
                || deadlocks.get() > 0;
        return new NaiveResult(requestCount, succeeded.get(), insufficientFunds.get(),
                deadlocks.get(), otherErrors.get(), customerTotal, globalTotal, mismatched, elapsedMs, broke);
    }

    private UserSession registerBenchUser(HttpClient client, String baseUrl, int idx) throws Exception {
        String handle = "bench_" + idx;
        String initialXsrf = fetchXsrf(client, baseUrl, null);
        String body = "{\"handle\":\"" + handle + "\",\"displayName\":\"Bench " + idx
                + "\",\"password\":\"bench-password-123\"}";
        HttpRequest signUp = HttpRequest.newBuilder(URI.create(baseUrl + "/api/users"))
                .header("Content-Type", "application/json")
                .header("Cookie", "XSRF-TOKEN=" + initialXsrf)
                .header("X-XSRF-TOKEN", initialXsrf)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> res = client.send(signUp, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(201, res.statusCode(), "Failed to sign up " + handle + ": " + res.body());

        String sessionToken = extractCookie(res, "WALLET_SESSION");
        assertTrue(!sessionToken.isBlank(), "Missing WALLET_SESSION for " + handle);
        String postLoginXsrf = fetchXsrf(client, baseUrl, "WALLET_SESSION=" + sessionToken);
        return new UserSession(handle, sessionToken, postLoginXsrf);
    }

    private String fetchXsrf(HttpClient client, String baseUrl, String cookieHeader) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + "/api/csrf")).GET();
        if (cookieHeader != null) {
            builder.header("Cookie", cookieHeader);
        }
        HttpResponse<String> res = client.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, res.statusCode(), "GET /api/csrf failed: " + res.statusCode());
        String xsrf = extractCookie(res, "XSRF-TOKEN");
        assertTrue(!xsrf.isBlank(), "Missing XSRF-TOKEN cookie");
        return xsrf;
    }

    private long queryDatabaseDeadlocks(boolean flushPool) {
        if (flushPool) {
            // Evict pooled backends so pgstat_shutdown_hook flushes pending deadlock counters immediately.
            dataSource.getHikariPoolMXBean().softEvictConnections();
        }
        Long count = tx.execute(status -> {
            if (flushPool) {
                long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (System.nanoTime() < deadlineNanos) {
                    jdbc.sql("select pg_stat_clear_snapshot()").query((rs, rowNum) -> 0).single();
                    int others = jdbc.sql("""
                                    select count(*) from pg_stat_activity
                                     where datname = current_database()
                                       and backend_type = 'client backend'
                                       and pid <> pg_backend_pid()
                                    """)
                            .query(Integer.class)
                            .single();
                    if (others == 0) {
                        break;
                    }
                    try {
                        Thread.sleep(25);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            jdbc.sql("select pg_stat_clear_snapshot()").query((rs, rowNum) -> 0).single();
            return jdbc.sql("select coalesce(deadlocks, 0) from pg_stat_database where datname = current_database()")
                    .query(Long.class)
                    .single();
        });
        return count == null ? 0L : count;
    }

    private boolean fetchAuditHealthy(HttpClient client, String baseUrl, ConcurrentLinkedQueue<String> errorSamples) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/audit/summary"))
                    .timeout(Duration.ofSeconds(15))
                    .GET()
                    .build();
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() != 200) {
                errorSamples.add("GET /api/audit/summary HTTP " + res.statusCode());
                return false;
            }
            JsonNode node = objectMapper.readTree(res.body());
            return node.path("healthy").asBoolean(false)
                    && node.path("totalCents").asLong(1L) == 0L
                    && node.path("mismatchedAccounts").asInt(1) == 0
                    && node.path("unbalancedTransactions").asInt(1) == 0;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            errorSamples.add("GET /api/audit/summary InterruptedException: " + ex.getMessage());
            return false;
        } catch (Exception ex) {
            errorSamples.add("GET /api/audit/summary " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
            return false;
        }
    }

    private List<HttpTransferSpec> generateHttpRequests(
            List<UserSession> users,
            int uniqueTransfers,
            int duplicatePercent,
            long seed
    ) {
        Random random = new Random(seed);
        List<HttpTransferSpec> unique = new ArrayList<>(uniqueTransfers);
        for (int i = 0; i < uniqueTransfers; i++) {
            int fromIdx = random.nextInt(users.size());
            int toIdx;
            do {
                toIdx = random.nextInt(users.size());
            } while (toIdx == fromIdx);
            long amountCents = 100L + random.nextInt(19_901);
            UUID key = UUID.nameUUIDFromBytes((seed + ":" + i).getBytes(StandardCharsets.UTF_8));
            String json = "{\"toHandle\":\"" + users.get(toIdx).handle()
                    + "\",\"amountCents\":" + amountCents
                    + ",\"description\":\"bench-" + i + "\"}";
            unique.add(new HttpTransferSpec(users.get(fromIdx), key, json));
        }
        int duplicateCount = (uniqueTransfers * duplicatePercent) / 100;
        List<HttpTransferSpec> all = new ArrayList<>(uniqueTransfers + duplicateCount);
        all.addAll(unique);
        for (int i = 0; i < duplicateCount; i++) {
            all.add(unique.get(random.nextInt(uniqueTransfers)));
        }
        Collections.shuffle(all, random);
        return all;
    }

    private LedgerCheck checkLedgerInvariants() {
        long customerTotal = jdbc.sql(
                        "select coalesce(sum(balance_cents), 0) from account where kind = 'CUSTOMER'")
                .query(Long.class).single();
        long globalTotal = jdbc.sql("select coalesce(sum(balance_cents), 0) from account")
                .query(Long.class).single();
        int mismatchedAccounts = jdbc.sql("""
                select count(*) from account a
                 where a.balance_cents <> (
                   select coalesce(sum(e.amount_cents), 0)
                     from ledger_entry e
                    where e.account_id = a.id
                 )
                """).query(Integer.class).single();
        int unbalancedTransactions = jdbc.sql("""
                select count(*) from ledger_transaction t
                 where (select coalesce(sum(e.amount_cents), 1)
                          from ledger_entry e
                         where e.transaction_id = t.id) <> 0
                """).query(Integer.class).single();
        int statementMismatches = jdbc.sql("""
                select count(*) from (
                  select balance_after_cents,
                         amount_cents,
                         coalesce(lag(balance_after_cents) over (partition by account_id order by id), 0) as prev_balance
                    from ledger_entry
                ) s
                where prev_balance + amount_cents <> balance_after_cents
                """).query(Integer.class).single();
        int negativeCustomers = jdbc.sql(
                        "select count(*) from account where kind = 'CUSTOMER' and balance_cents < 0")
                .query(Integer.class).single();
        int duplicateKeyTransactions = jdbc.sql("""
                select count(*) from (
                  select transaction_id
                    from idempotency_key
                   where transaction_id is not null
                   group by transaction_id
                  having count(*) > 1
                ) d
                """).query(Integer.class).single();
        int unlinkedKeys = jdbc.sql("select count(*) from idempotency_key where transaction_id is null")
                .query(Integer.class).single();
        int transferTransactionCount = jdbc.sql(
                        "select count(*) from ledger_transaction where kind = 'TRANSFER'")
                .query(Integer.class).single();
        return new LedgerCheck(
                customerTotal,
                globalTotal,
                mismatchedAccounts,
                unbalancedTransactions,
                statementMismatches,
                negativeCustomers,
                duplicateKeyTransactions,
                unlinkedKeys,
                transferTransactionCount
        );
    }

    private void resetDatabase() {
        jdbc.sql("""
                truncate spring_session_attributes, spring_session,
                         app_user, account, ledger_transaction, ledger_entry,
                         idempotency_key, reconciliation restart identity
                """).update();
    }

    private String extractCookie(HttpResponse<?> res, String name) {
        for (String header : res.headers().allValues("set-cookie")) {
            String first = header.split(";", 2)[0];
            int eq = first.indexOf('=');
            if (eq > 0 && first.substring(0, eq).trim().equals(name)) {
                return first.substring(eq + 1).trim();
            }
        }
        return "";
    }

    private Map<String, Object> invariant(String id, String label, String expected, String actual, boolean passed) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("label", label);
        map.put("expected", expected);
        map.put("actual", actual);
        map.put("passed", passed);
        return map;
    }

    private long percentileMicros(long[] sorted, double p) {
        if (sorted.length == 0) return 0L;
        int idx = Math.min(sorted.length - 1, Math.max(0, (int) Math.ceil(sorted.length * p) - 1));
        return sorted[idx];
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private String formatBrl(long cents) {
        String sign = cents < 0 ? "− " : "";
        long abs = Math.abs(cents);
        long whole = abs / 100;
        long fraction = abs % 100;
        String grouped = String.format(Locale.US, "%,d", whole).replace(',', '.');
        return String.format("%sR$ %s,%02d", sign, grouped, fraction);
    }

    private int intProp(String key, int fallback) {
        String raw = System.getProperty(key);
        return (raw == null || raw.isBlank()) ? fallback : Integer.parseInt(raw.trim());
    }

    private long longProp(String key, long fallback) {
        String raw = System.getProperty(key);
        return (raw == null || raw.isBlank()) ? fallback : Long.parseLong(raw.trim());
    }

    private String resolveMeta(String sysKey, String envKey, String fallback) {
        String sys = System.getProperty(sysKey);
        if (sys != null && !sys.isBlank()) return sys.trim();
        String env = System.getenv(envKey);
        if (env != null && !env.isBlank()) return env.trim();
        return fallback;
    }

    private boolean hasSqlState(Throwable ex, String targetSqlState) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof SQLException sqlEx && targetSqlState.equals(sqlEx.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private record UserSession(String handle, String sessionToken, String xsrfToken) {
        String cookieHeader() {
            return "WALLET_SESSION=" + sessionToken + "; XSRF-TOKEN=" + xsrfToken;
        }
    }

    private record HttpTransferSpec(UserSession from, UUID idempotencyKey, String jsonBody) {
    }

    private record NaiveResult(
            int requests,
            int succeeded,
            int insufficientFunds,
            int deadlocks,
            int otherErrors,
            long customerTotalCents,
            long globalTotalCents,
            int mismatchedAccounts,
            long elapsedMs,
            boolean brokeInvariant
    ) {
    }

    private record LedgerCheck(
            long customerTotalCents,
            long globalTotalCents,
            int mismatchedAccounts,
            int unbalancedTransactions,
            int statementMismatches,
            int negativeCustomers,
            int duplicateKeyTransactions,
            int unlinkedKeys,
            int transferTransactionCount
    ) {
    }
}
