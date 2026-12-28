package io.github.jmatheusmuniz.ledger.wallet;

import io.github.jmatheusmuniz.ledger.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = "spring.datasource.hikari.maximum-pool-size=16")
@Import(TestcontainersConfiguration.class)
class NaiveTransferIntegrationTest {

    private static final int ACCOUNT_COUNT = 20;
    private static final long INITIAL_BALANCE_CENTS = 100_000L;
    private static final long EXPECTED_CUSTOMER_TOTAL_CENTS = ACCOUNT_COUNT * INITIAL_BALANCE_CENTS;
    private static final int TRANSFER_COUNT = 500;
    private static final int MAX_IN_FLIGHT = 16;
    private static final long SEED = 42L;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private TransferService transferService;

    @BeforeEach
    void cleanDatabase() {
        jdbc.sql("""
                truncate app_user, account, ledger_transaction, ledger_entry,
                         idempotency_key, reconciliation restart identity
                """).update();
    }

    @Test
    void naiveTransferLosesUpdatesOrDeadlocksUnderConcurrency() throws InterruptedException {
        long issuerId = jdbc.sql("insert into account (kind) values ('ISSUER') returning id")
                .query(Long.class)
                .single();

        List<Long> accountIds = new ArrayList<>(ACCOUNT_COUNT);
        for (int i = 0; i < ACCOUNT_COUNT; i++) {
            UUID userId = jdbc.sql("""
                    insert into app_user (handle, display_name)
                    values (:handle, :name) returning id
                    """)
                    .param("handle", "user_" + i)
                    .param("name", "User " + i)
                    .query(UUID.class)
                    .single();
            long accountId = jdbc.sql("""
                    insert into account (user_id, kind)
                    values (:userId, 'CUSTOMER') returning id
                    """)
                    .param("userId", userId)
                    .query(Long.class)
                    .single();
            accountIds.add(accountId);
            transferService.issueInitialCredit(
                    issuerId, accountId, Money.ofCents(INITIAL_BALANCE_CENTS), "initial credit");
        }

        List<TransferRequest> requests = generateRequests(accountIds);
        NaiveTransferService naive = new NaiveTransferService(jdbc, tx);

        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger insufficientFunds = new AtomicInteger();
        AtomicInteger deadlocks = new AtomicInteger();
        AtomicInteger otherErrors = new AtomicInteger();
        Semaphore semaphore = new Semaphore(MAX_IN_FLIGHT);

        long startNanos = System.nanoTime();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (TransferRequest request : requests) {
                executor.submit(() -> {
                    try {
                        semaphore.acquire();
                        try {
                            naive.transfer(request.fromId(), request.toId(), request.amountCents(), "naive");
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
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        long customerTotalCents = jdbc.sql(
                        "select coalesce(sum(balance_cents), 0) from account where kind = 'CUSTOMER'")
                .query(Long.class)
                .single();
        long globalTotalCents = jdbc.sql("select coalesce(sum(balance_cents), 0) from account")
                .query(Long.class)
                .single();
        int mismatchedAccounts = jdbc.sql("""
                select count(*) from account a
                 where a.balance_cents <> (
                   select coalesce(sum(e.amount_cents), 0)
                     from ledger_entry e
                    where e.account_id = a.id
                 )
                """).query(Integer.class).single();

        System.out.printf(
                "NAIVE_RESULT requests=%d succeeded=%d insufficient=%d deadlocks=%d otherErrors=%d "
                        + "customerTotalCents=%d expectedCents=%d diffCents=%d globalTotalCents=%d "
                        + "mismatchedAccounts=%d elapsedMs=%d%n",
                TRANSFER_COUNT,
                succeeded.get(),
                insufficientFunds.get(),
                deadlocks.get(),
                otherErrors.get(),
                customerTotalCents,
                EXPECTED_CUSTOMER_TOTAL_CENTS,
                customerTotalCents - EXPECTED_CUSTOMER_TOTAL_CENTS,
                globalTotalCents,
                mismatchedAccounts,
                elapsedMs
        );

        boolean brokeInvariant = customerTotalCents != EXPECTED_CUSTOMER_TOTAL_CENTS
                || globalTotalCents != 0L
                || mismatchedAccounts > 0
                || deadlocks.get() > 0;
        assertTrue(brokeInvariant,
                "Expected naive transfer without row locks to corrupt balances or hit deadlocks");
    }

    private List<TransferRequest> generateRequests(List<Long> accountIds) {
        Random random = new Random(SEED);
        List<TransferRequest> requests = new ArrayList<>(TRANSFER_COUNT);
        for (int i = 0; i < TRANSFER_COUNT; i++) {
            int fromIdx = random.nextInt(accountIds.size());
            int toIdx;
            do {
                toIdx = random.nextInt(accountIds.size());
            } while (toIdx == fromIdx);
            long amountCents = 100L + random.nextInt(19_901);
            requests.add(new TransferRequest(accountIds.get(fromIdx), accountIds.get(toIdx), amountCents));
        }
        return requests;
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

    private record TransferRequest(long fromId, long toId, long amountCents) {
    }
}
