package io.github.jmatheusmuniz.ledger.wallet;

import io.github.jmatheusmuniz.ledger.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = "spring.datasource.hikari.maximum-pool-size=16")
@Import(TestcontainersConfiguration.class)
class TransferConcurrencyIntegrationTest {

    private static final int ACCOUNT_COUNT = 20;
    private static final long INITIAL_BALANCE_CENTS = 100_000L;
    private static final long EXPECTED_CUSTOMER_TOTAL_CENTS = ACCOUNT_COUNT * INITIAL_BALANCE_CENTS;
    private static final int TRANSFER_COUNT = 500;
    private static final int MAX_IN_FLIGHT = 16;
    private static final long SEED = 42L;

    @Autowired
    private JdbcClient jdbc;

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
    void orderedLockingTransferPreservesAllInvariantsUnderConcurrency() throws InterruptedException {
        long issuerId = createIssuerAccount();
        List<CustomerAccount> accounts = new ArrayList<>(ACCOUNT_COUNT);
        for (int i = 0; i < ACCOUNT_COUNT; i++) {
            CustomerAccount account = createCustomerAccount("user_" + i, "User " + i);
            accounts.add(account);
            transferService.issueInitialCredit(
                    issuerId, account.accountId(), Money.ofCents(INITIAL_BALANCE_CENTS), "initial credit");
        }

        List<TransferRequest> requests = generateRequests(accounts);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger insufficientFunds = new AtomicInteger();
        AtomicInteger deadlocks = new AtomicInteger();
        AtomicInteger unexpectedErrors = new AtomicInteger();
        Semaphore semaphore = new Semaphore(MAX_IN_FLIGHT);

        long startNanos = System.nanoTime();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (TransferRequest request : requests) {
                executor.submit(() -> {
                    try {
                        semaphore.acquire();
                        try {
                            transferService.transfer(
                                    request.from().userId(),
                                    UUID.randomUUID(),
                                    request.from().accountId(),
                                    request.to().accountId(),
                                    Money.ofCents(request.amountCents()),
                                    "ordered"
                            );
                            succeeded.incrementAndGet();
                        } finally {
                            semaphore.release();
                        }
                    } catch (InsufficientFundsException ex) {
                        insufficientFunds.incrementAndGet();
                    } catch (Throwable ex) {
                        if (hasSqlState(ex, "40P01")) {
                            deadlocks.incrementAndGet();
                        } else {
                            unexpectedErrors.incrementAndGet();
                        }
                    }
                });
            }
        }
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        LedgerCheck check = checkLedgerInvariants();
        System.out.printf(
                "ORDERED_RESULT requests=%d succeeded=%d insufficient=%d deadlocks=%d unexpectedErrors=%d "
                        + "customerTotalCents=%d globalTotalCents=%d mismatchedAccounts=%d "
                        + "unbalancedTransactions=%d statementMismatches=%d negativeCustomers=%d elapsedMs=%d%n",
                TRANSFER_COUNT,
                succeeded.get(),
                insufficientFunds.get(),
                deadlocks.get(),
                unexpectedErrors.get(),
                check.customerTotalCents(),
                check.globalTotalCents(),
                check.mismatchedAccounts(),
                check.unbalancedTransactions(),
                check.statementMismatches(),
                check.negativeCustomers(),
                elapsedMs
        );

        assertEquals(EXPECTED_CUSTOMER_TOTAL_CENTS, check.customerTotalCents());
        assertEquals(0L, check.globalTotalCents());
        assertEquals(0, check.mismatchedAccounts());
        assertEquals(0, check.unbalancedTransactions());
        assertEquals(0, check.statementMismatches());
        assertEquals(0, check.negativeCustomers());
        assertEquals(TRANSFER_COUNT, succeeded.get() + insufficientFunds.get());
        assertEquals(0, deadlocks.get());
        assertEquals(0, unexpectedErrors.get());
    }

    @Test
    void orderedLockingAvoidsDeadlocksOnOppositeTransfers() throws InterruptedException {
        long issuerId = createIssuerAccount();
        CustomerAccount ana = createCustomerAccount("ana", "Ana");
        CustomerAccount bruno = createCustomerAccount("bruno", "Bruno");

        transferService.issueInitialCredit(issuerId, ana.accountId(), Money.ofCents(1_000_000L), "seed ana");
        transferService.issueInitialCredit(issuerId, bruno.accountId(), Money.ofCents(1_000_000L), "seed bruno");

        int total = 200;
        CountDownLatch ready = new CountDownLatch(total);
        CountDownLatch start = new CountDownLatch(1);
        Semaphore semaphore = new Semaphore(MAX_IN_FLIGHT);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger deadlocks = new AtomicInteger();
        AtomicInteger unexpectedErrors = new AtomicInteger();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < total; i++) {
                CustomerAccount from = (i % 2 == 0) ? ana : bruno;
                CustomerAccount to = (i % 2 == 0) ? bruno : ana;
                executor.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        semaphore.acquire();
                        try {
                            transferService.transfer(
                                    from.userId(),
                                    UUID.randomUUID(),
                                    from.accountId(),
                                    to.accountId(),
                                    Money.ofCents(100L),
                                    "opposite"
                            );
                            succeeded.incrementAndGet();
                        } finally {
                            semaphore.release();
                        }
                    } catch (Throwable ex) {
                        if (hasSqlState(ex, "40P01")) {
                            deadlocks.incrementAndGet();
                        } else {
                            unexpectedErrors.incrementAndGet();
                        }
                    }
                });
            }
            ready.await();
            start.countDown();
        }

        LedgerCheck check = checkLedgerInvariants();
        assertEquals(total, succeeded.get());
        assertEquals(0, deadlocks.get());
        assertEquals(0, unexpectedErrors.get());
        assertEquals(2_000_000L, check.customerTotalCents());
        assertEquals(0L, check.globalTotalCents());
        assertEquals(0, check.mismatchedAccounts());
        assertEquals(0, check.unbalancedTransactions());
        assertEquals(0, check.statementMismatches());
    }

    private LedgerCheck checkLedgerInvariants() {
        long customerTotal = jdbc.sql(
                        "select coalesce(sum(balance_cents), 0) from account where kind = 'CUSTOMER'")
                .query(Long.class).single();
        long globalTotal = jdbc.sql(
                        "select coalesce(sum(balance_cents), 0) from account")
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
        return new LedgerCheck(
                customerTotal,
                globalTotal,
                mismatchedAccounts,
                unbalancedTransactions,
                statementMismatches,
                negativeCustomers
        );
    }

    private long createIssuerAccount() {
        return jdbc.sql("insert into account (kind) values ('ISSUER') returning id")
                .query(Long.class).single();
    }

    private CustomerAccount createCustomerAccount(String handle, String displayName) {
        UUID userId = jdbc.sql("insert into app_user (handle, display_name) values (:handle, :name) returning id")
                .param("handle", handle)
                .param("name", displayName)
                .query(UUID.class).single();
        long accountId = jdbc.sql("insert into account (user_id, kind) values (:userId, 'CUSTOMER') returning id")
                .param("userId", userId)
                .query(Long.class).single();
        return new CustomerAccount(userId, accountId);
    }

    private List<TransferRequest> generateRequests(List<CustomerAccount> accounts) {
        Random random = new Random(SEED);
        List<TransferRequest> requests = new ArrayList<>(TRANSFER_COUNT);
        for (int i = 0; i < TRANSFER_COUNT; i++) {
            int fromIdx = random.nextInt(accounts.size());
            int toIdx;
            do {
                toIdx = random.nextInt(accounts.size());
            } while (toIdx == fromIdx);
            long amountCents = 100L + random.nextInt(19_901);
            requests.add(new TransferRequest(accounts.get(fromIdx), accounts.get(toIdx), amountCents));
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

    private record CustomerAccount(UUID userId, long accountId) {
    }

    private record TransferRequest(CustomerAccount from, CustomerAccount to, long amountCents) {
    }

    private record LedgerCheck(
            long customerTotalCents,
            long globalTotalCents,
            int mismatchedAccounts,
            int unbalancedTransactions,
            int statementMismatches,
            int negativeCustomers
    ) {
    }
}
