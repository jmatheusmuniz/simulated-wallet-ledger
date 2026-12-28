package io.github.jmatheusmuniz.ledger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LedgerSchemaIntegrationTest {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionTemplate tx;

    @BeforeEach
    void cleanDatabase() {
        jdbc.sql("""
                truncate app_user, account, ledger_transaction, ledger_entry,
                         idempotency_key, reconciliation restart identity
                """).update();
    }

    @Test
    void acceptsBalancedDoubleEntryTransactionAndReconcilesToZero() {
        long issuerId = createIssuerAccount();
        long anaId = createCustomerAccount("ana", "Ana");
        long brunoId = createCustomerAccount("bruno", "Bruno");

        recordTransaction("INITIAL_CREDIT", issuerId, anaId, 100_000L, "initial credit");
        recordTransaction("TRANSFER", anaId, brunoId, 25_000L, "lunch");

        ReconciliationRow result = jdbc.sql("""
                insert into reconciliation (accounts, transactions, mismatched_accounts, unbalanced_transactions, total_cents)
                select
                  (select count(*) from account),
                  (select count(*) from ledger_transaction),
                  (select count(*) from account a
                    where a.balance_cents <> (select coalesce(sum(e.amount_cents), 0) from ledger_entry e where e.account_id = a.id)),
                  (select count(*) from ledger_transaction t
                    where (select coalesce(sum(e.amount_cents), 1) from ledger_entry e where e.transaction_id = t.id) <> 0),
                  (select sum(balance_cents) from account)
                returning accounts, transactions, mismatched_accounts, unbalanced_transactions, total_cents
                """).query(ReconciliationRow.class).single();

        assertEquals(3, result.accounts());
        assertEquals(2L, result.transactions());
        assertEquals(0, result.mismatchedAccounts());
        assertEquals(0, result.unbalancedTransactions());
        assertEquals(0L, result.totalCents());
    }

    @Test
    void rejectsTransactionWithoutEntries() {
        long issuerId = createIssuerAccount();
        long anaId = createCustomerAccount("ana", "Ana");

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                tx.executeWithoutResult(status -> insertTransaction("INITIAL_CREDIT", issuerId, anaId, 5_000L)));

        assertRootMessageContains(ex, "is not balanced");
    }

    @Test
    void rejectsTransactionWithSingleEntry() {
        long issuerId = createIssuerAccount();
        long anaId = createCustomerAccount("ana", "Ana");

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                tx.executeWithoutResult(status -> {
                    UUID txId = insertTransaction("INITIAL_CREDIT", issuerId, anaId, 5_000L);
                    insertEntry(txId, issuerId, -5_000L, -5_000L);
                }));

        assertRootMessageContains(ex, "is not balanced");
    }

    @Test
    void rejectsTransactionWithMismatchedEntrySum() {
        long issuerId = createIssuerAccount();
        long anaId = createCustomerAccount("ana", "Ana");

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                tx.executeWithoutResult(status -> {
                    UUID txId = insertTransaction("INITIAL_CREDIT", issuerId, anaId, 5_000L);
                    insertEntry(txId, issuerId, -5_000L, -5_000L);
                    insertEntry(txId, anaId, 4_000L, 4_000L);
                }));

        assertRootMessageContains(ex, "is not balanced");
    }

    @Test
    void rejectsTransactionWithWrongAccountEntry() {
        long issuerId = createIssuerAccount();
        long anaId = createCustomerAccount("ana", "Ana");
        long brunoId = createCustomerAccount("bruno", "Bruno");

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                tx.executeWithoutResult(status -> {
                    UUID txId = insertTransaction("INITIAL_CREDIT", issuerId, anaId, 5_000L);
                    insertEntry(txId, issuerId, -5_000L, -5_000L);
                    insertEntry(txId, brunoId, 5_000L, 5_000L);
                }));

        assertRootMessageContains(ex, "is not balanced");
    }

    @Test
    void rejectsTransactionWithExtraThirdEntry() {
        long issuerId = createIssuerAccount();
        long anaId = createCustomerAccount("ana", "Ana");
        long brunoId = createCustomerAccount("bruno", "Bruno");

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                tx.executeWithoutResult(status -> {
                    UUID txId = insertTransaction("INITIAL_CREDIT", issuerId, anaId, 5_000L);
                    insertEntry(txId, issuerId, -5_000L, -5_000L);
                    insertEntry(txId, anaId, 5_000L, 5_000L);
                    insertEntry(txId, brunoId, 100L, 100L);
                }));

        assertRootMessageContains(ex, "is not balanced");
    }

    @Test
    void rejectsSelfTransferAndNonPositiveAmount() {
        long issuerId = createIssuerAccount();
        long anaId = createCustomerAccount("ana", "Ana");

        assertThrows(DataIntegrityViolationException.class, () ->
                tx.executeWithoutResult(status -> insertTransaction("TRANSFER", anaId, anaId, 100L)));
        assertThrows(DataIntegrityViolationException.class, () ->
                tx.executeWithoutResult(status -> insertTransaction("INITIAL_CREDIT", issuerId, anaId, 0L)));
        assertThrows(DataIntegrityViolationException.class, () ->
                tx.executeWithoutResult(status -> insertTransaction("INITIAL_CREDIT", issuerId, anaId, -100L)));
    }

    @Test
    void rejectsUpdatingAndDeletingLedgerEntry() {
        long issuerId = createIssuerAccount();
        long anaId = createCustomerAccount("ana", "Ana");
        UUID txId = recordTransaction("INITIAL_CREDIT", issuerId, anaId, 5_000L, "seed");

        DataAccessException updateEx = assertThrows(DataAccessException.class, () ->
                jdbc.sql("update ledger_entry set amount_cents = 1 where transaction_id = :txId")
                        .param("txId", txId)
                        .update());
        assertRootMessageContains(updateEx, "ledger is append-only (ledger_entry)");

        DataAccessException deleteEx = assertThrows(DataAccessException.class, () ->
                jdbc.sql("delete from ledger_entry where transaction_id = :txId")
                        .param("txId", txId)
                        .update());
        assertRootMessageContains(deleteEx, "ledger is append-only (ledger_entry)");
    }

    @Test
    void rejectsUpdatingAndDeletingLedgerTransaction() {
        long issuerId = createIssuerAccount();
        long anaId = createCustomerAccount("ana", "Ana");
        UUID txId = recordTransaction("INITIAL_CREDIT", issuerId, anaId, 5_000L, "seed");

        DataAccessException updateEx = assertThrows(DataAccessException.class, () ->
                jdbc.sql("update ledger_transaction set description = 'tampered' where id = :txId")
                        .param("txId", txId)
                        .update());
        assertRootMessageContains(updateEx, "ledger is append-only (ledger_transaction)");

        DataAccessException deleteEx = assertThrows(DataAccessException.class, () ->
                jdbc.sql("delete from ledger_transaction where id = :txId")
                        .param("txId", txId)
                        .update());
        assertRootMessageContains(deleteEx, "ledger is append-only (ledger_transaction)");
    }

    @Test
    void rejectsNegativeCustomerBalanceButAllowsNegativeIssuer() {
        long issuerId = createIssuerAccount();
        long anaId = createCustomerAccount("ana", "Ana");

        DataIntegrityViolationException ex = assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.sql("update account set balance_cents = -1 where id = :id")
                        .param("id", anaId)
                        .update());
        assertRootMessageContains(ex, "customer_balance_not_negative");

        int updated = jdbc.sql("update account set balance_cents = -100000 where id = :id")
                .param("id", issuerId)
                .update();
        assertEquals(1, updated);
    }

    @Test
    void rejectsSecondIssuerAccount() {
        createIssuerAccount();

        DataIntegrityViolationException ex = assertThrows(DataIntegrityViolationException.class,
                this::createIssuerAccount);
        assertRootMessageContains(ex, "only_one_issuer");
    }

    @Test
    void rejectsInvalidAccountKindAndUserIdCombinations() {
        UUID userId = createUser("ana", "Ana");

        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.sql("insert into account (user_id, kind) values (null, 'CUSTOMER')").update());
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.sql("insert into account (user_id, kind) values (:userId, 'ISSUER')")
                        .param("userId", userId)
                        .update());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ab", "Ana", "ana-silva", ""})
    void rejectsInvalidUserHandles(String invalidHandle) {
        assertThrows(DataIntegrityViolationException.class, () -> createUser(invalidHandle, "Invalid"));
    }

    @Test
    void acceptsValidUserHandle() {
        UUID userId = createUser("ana_01", "Ana 01");
        assertEquals("ana_01", jdbc.sql("select handle from app_user where id = :id")
                .param("id", userId)
                .query(String.class)
                .single());
    }

    private UUID createUser(String handle, String displayName) {
        return jdbc.sql("insert into app_user (handle, display_name) values (:handle, :displayName) returning id")
                .param("handle", handle)
                .param("displayName", displayName)
                .query(UUID.class)
                .single();
    }

    private long createIssuerAccount() {
        return jdbc.sql("insert into account (kind) values ('ISSUER') returning id")
                .query(Long.class)
                .single();
    }

    private long createCustomerAccount(String handle, String displayName) {
        UUID userId = createUser(handle, displayName);
        return jdbc.sql("insert into account (user_id, kind) values (:userId, 'CUSTOMER') returning id")
                .param("userId", userId)
                .query(Long.class)
                .single();
    }

    private UUID recordTransaction(String kind, long fromId, long toId, long amountCents, String description) {
        return tx.execute(status -> {
            long fromBalance = jdbc.sql("""
                    update account set balance_cents = balance_cents - :amount
                    where id = :id returning balance_cents
                    """).param("amount", amountCents).param("id", fromId).query(Long.class).single();
            long toBalance = jdbc.sql("""
                    update account set balance_cents = balance_cents + :amount
                    where id = :id returning balance_cents
                    """).param("amount", amountCents).param("id", toId).query(Long.class).single();

            UUID txId = jdbc.sql("""
                    insert into ledger_transaction (kind, from_account_id, to_account_id, amount_cents, description)
                    values (:kind, :fromId, :toId, :amount, :description)
                    returning id
                    """)
                    .param("kind", kind)
                    .param("fromId", fromId)
                    .param("toId", toId)
                    .param("amount", amountCents)
                    .param("description", description)
                    .query(UUID.class)
                    .single();

            insertEntry(txId, fromId, -amountCents, fromBalance);
            insertEntry(txId, toId, amountCents, toBalance);
            return txId;
        });
    }

    private UUID insertTransaction(String kind, long fromId, long toId, long amountCents) {
        return jdbc.sql("""
                insert into ledger_transaction (kind, from_account_id, to_account_id, amount_cents)
                values (:kind, :fromId, :toId, :amount)
                returning id
                """)
                .param("kind", kind)
                .param("fromId", fromId)
                .param("toId", toId)
                .param("amount", amountCents)
                .query(UUID.class)
                .single();
    }

    private void insertEntry(UUID txId, long accountId, long amountCents, long balanceAfterCents) {
        jdbc.sql("""
                insert into ledger_entry (transaction_id, account_id, amount_cents, balance_after_cents)
                values (:txId, :accountId, :amount, :balanceAfter)
                """)
                .param("txId", txId)
                .param("accountId", accountId)
                .param("amount", amountCents)
                .param("balanceAfter", balanceAfterCents)
                .update();
    }

    private void assertRootMessageContains(Throwable ex, String expectedFragment) {
        Throwable root = ex;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        String message = root.getMessage() == null ? "" : root.getMessage();
        assertTrue(message.contains(expectedFragment),
                "Expected root cause containing '%s', got '%s'".formatted(expectedFragment, message));
    }

    record ReconciliationRow(
            int accounts,
            long transactions,
            int mismatchedAccounts,
            int unbalancedTransactions,
            long totalCents
    ) {
    }
}
