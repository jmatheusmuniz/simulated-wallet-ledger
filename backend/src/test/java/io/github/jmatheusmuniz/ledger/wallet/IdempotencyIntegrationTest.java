package io.github.jmatheusmuniz.ledger.wallet;

import io.github.jmatheusmuniz.ledger.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = "spring.datasource.hikari.maximum-pool-size=16")
@Import(TestcontainersConfiguration.class)
class IdempotencyIntegrationTest {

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
    void fiftyConcurrentIdenticalRequestsProduceSingleTransfer() throws InterruptedException {
        long issuerId = createIssuerAccount();
        AccountRef ana = createCustomer("ana", "Ana", issuerId, 100_000L);
        AccountRef bruno = createCustomer("bruno", "Bruno", issuerId, 100_000L);

        UUID idempotencyKey = UUID.randomUUID();
        int requests = 50;
        CountDownLatch ready = new CountDownLatch(requests);
        CountDownLatch start = new CountDownLatch(1);
        Semaphore semaphore = new Semaphore(16);
        ConcurrentLinkedQueue<TransferExecution> executions = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < requests; i++) {
                executor.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        semaphore.acquire();
                        try {
                            executions.add(transferService.transfer(
                                    ana.userId(),
                                    idempotencyKey,
                                    ana.accountId(),
                                    bruno.accountId(),
                                    Money.ofCents(5_000L),
                                    "coffee"
                            ));
                        } finally {
                            semaphore.release();
                        }
                    } catch (Throwable ex) {
                        errors.add(ex);
                    }
                });
            }
            ready.await();
            start.countDown();
        }

        assertTrue(errors.isEmpty(), "Expected no errors, got: " + errors);
        assertEquals(requests, executions.size());

        List<TransferExecution> results = new ArrayList<>(executions);
        long freshCount = results.stream().filter(e -> !e.replayed()).count();
        long replayedCount = results.stream().filter(TransferExecution::replayed).count();
        assertEquals(1L, freshCount);
        assertEquals(requests - 1L, replayedCount);

        TransferResult expectedReceipt = results.getFirst().receipt();
        for (TransferExecution execution : results) {
            assertEquals(expectedReceipt.transactionId(), execution.receipt().transactionId());
            assertEquals(expectedReceipt.fromBalanceAfterCents(), execution.receipt().fromBalanceAfterCents());
            assertEquals(expectedReceipt.toBalanceAfterCents(), execution.receipt().toBalanceAfterCents());
            assertEquals(expectedReceipt.createdAt(), execution.receipt().createdAt());
        }

        assertEquals(1L, count("select count(*) from ledger_transaction where kind = 'TRANSFER'"));
        assertEquals(1L, count("select count(*) from idempotency_key"));
        assertEquals(95_000L, balanceOf(ana.accountId()));
        assertEquals(105_000L, balanceOf(bruno.accountId()));
        assertEquals(0L, count("select sum(balance_cents) from account"));
    }

    @Test
    void reusingKeyWithDifferentPayloadThrowsConflict() {
        long issuerId = createIssuerAccount();
        AccountRef ana = createCustomer("ana", "Ana", issuerId, 100_000L);
        AccountRef bruno = createCustomer("bruno", "Bruno", issuerId, 0L);
        AccountRef carla = createCustomer("carla", "Carla", issuerId, 0L);

        UUID key = UUID.randomUUID();
        TransferExecution first = transferService.transfer(
                ana.userId(), key, ana.accountId(), bruno.accountId(), Money.ofCents(5_000L), "lunch");
        assertFalse(first.replayed());

        TransferExecution replayed = transferService.transfer(
                ana.userId(), key, ana.accountId(), bruno.accountId(), Money.ofCents(5_000L), "  lunch  ");
        assertTrue(replayed.replayed());
        assertEquals(first.receipt().transactionId(), replayed.receipt().transactionId());

        assertThrows(IdempotencyConflictException.class, () ->
                transferService.transfer(
                        ana.userId(), key, ana.accountId(), bruno.accountId(), Money.ofCents(6_000L), "lunch"));
        assertThrows(IdempotencyConflictException.class, () ->
                transferService.transfer(
                        ana.userId(), key, ana.accountId(), carla.accountId(), Money.ofCents(5_000L), "lunch"));
        assertThrows(IdempotencyConflictException.class, () ->
                transferService.transfer(
                        ana.userId(), key, ana.accountId(), bruno.accountId(), Money.ofCents(5_000L), "dinner"));

        assertEquals(1L, count("select count(*) from ledger_transaction where kind = 'TRANSFER'"));
        assertEquals(95_000L, balanceOf(ana.accountId()));
        assertEquals(5_000L, balanceOf(bruno.accountId()));
        assertEquals(0L, balanceOf(carla.accountId()));
    }

    @Test
    void sameKeyForDifferentUsersIsIsolated() {
        long issuerId = createIssuerAccount();
        AccountRef ana = createCustomer("ana", "Ana", issuerId, 100_000L);
        AccountRef bruno = createCustomer("bruno", "Bruno", issuerId, 100_000L);

        UUID sharedKey = UUID.randomUUID();
        TransferExecution anaTx = transferService.transfer(
                ana.userId(), sharedKey, ana.accountId(), bruno.accountId(), Money.ofCents(1_000L), "from ana");
        TransferExecution brunoTx = transferService.transfer(
                bruno.userId(), sharedKey, bruno.accountId(), ana.accountId(), Money.ofCents(2_000L), "from bruno");

        assertFalse(anaTx.replayed());
        assertFalse(brunoTx.replayed());
        assertEquals(2L, count("select count(*) from ledger_transaction where kind = 'TRANSFER'"));
        assertEquals(2L, count("select count(*) from idempotency_key"));
        assertEquals(101_000L, balanceOf(ana.accountId()));
        assertEquals(99_000L, balanceOf(bruno.accountId()));
    }

    @Test
    void insufficientFundsRollsBackKeyAndAllowsLaterRetry() {
        long issuerId = createIssuerAccount();
        AccountRef ana = createCustomer("ana", "Ana", issuerId, 1_000L);
        AccountRef bruno = createCustomer("bruno", "Bruno", issuerId, 0L);

        UUID key = UUID.randomUUID();
        assertThrows(InsufficientFundsException.class, () ->
                transferService.transfer(
                        ana.userId(), key, ana.accountId(), bruno.accountId(), Money.ofCents(5_000L), "retry"));

        assertEquals(0L, count("select count(*) from idempotency_key"));
        assertEquals(0L, count("select count(*) from ledger_transaction where kind = 'TRANSFER'"));

        transferService.issueInitialCredit(issuerId, ana.accountId(), Money.ofCents(5_000L), "top up");

        TransferExecution retried = transferService.transfer(
                ana.userId(), key, ana.accountId(), bruno.accountId(), Money.ofCents(5_000L), "retry");
        assertFalse(retried.replayed());

        TransferExecution replayed = transferService.transfer(
                ana.userId(), key, ana.accountId(), bruno.accountId(), Money.ofCents(5_000L), "retry");
        assertTrue(replayed.replayed());
        assertEquals(retried.receipt().transactionId(), replayed.receipt().transactionId());
        assertEquals(1_000L, balanceOf(ana.accountId()));
        assertEquals(5_000L, balanceOf(bruno.accountId()));
    }

    @Test
    void concurrentInsufficientFundsRequestsLeaveNoOrphanKey() throws InterruptedException {
        long issuerId = createIssuerAccount();
        AccountRef ana = createCustomer("ana", "Ana", issuerId, 1_000L);
        AccountRef bruno = createCustomer("bruno", "Bruno", issuerId, 0L);

        UUID key = UUID.randomUUID();
        int requests = 10;
        CountDownLatch ready = new CountDownLatch(requests);
        CountDownLatch start = new CountDownLatch(1);
        ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < requests; i++) {
                executor.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        transferService.transfer(
                                ana.userId(), key, ana.accountId(), bruno.accountId(), Money.ofCents(5_000L), "fail");
                    } catch (Throwable ex) {
                        errors.add(ex);
                    }
                });
            }
            ready.await();
            start.countDown();
        }

        assertEquals(requests, errors.size());
        assertTrue(errors.stream().allMatch(InsufficientFundsException.class::isInstance),
                "Expected only InsufficientFundsException, got: " + errors);
        assertEquals(0L, count("select count(*) from idempotency_key"));
        assertEquals(0L, count("select count(*) from ledger_transaction where kind = 'TRANSFER'"));

        transferService.issueInitialCredit(issuerId, ana.accountId(), Money.ofCents(5_000L), "top up");
        TransferExecution afterTopUp = transferService.transfer(
                ana.userId(), key, ana.accountId(), bruno.accountId(), Money.ofCents(5_000L), "fail");
        assertFalse(afterTopUp.replayed());
        assertEquals(1L, count("select count(*) from idempotency_key"));
    }

    private long createIssuerAccount() {
        return jdbc.sql("insert into account (kind) values ('ISSUER') returning id")
                .query(Long.class).single();
    }

    private AccountRef createCustomer(String handle, String name, long issuerId, long initialCents) {
        UUID userId = jdbc.sql("insert into app_user (handle, display_name) values (:handle, :name) returning id")
                .param("handle", handle)
                .param("name", name)
                .query(UUID.class).single();
        long accountId = jdbc.sql("insert into account (user_id, kind) values (:userId, 'CUSTOMER') returning id")
                .param("userId", userId)
                .query(Long.class).single();
        if (initialCents > 0) {
            transferService.issueInitialCredit(issuerId, accountId, Money.ofCents(initialCents), "seed");
        }
        return new AccountRef(userId, accountId);
    }

    private long balanceOf(long accountId) {
        return jdbc.sql("select balance_cents from account where id = :id")
                .param("id", accountId)
                .query(Long.class).single();
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private record AccountRef(UUID userId, long accountId) {
    }
}
