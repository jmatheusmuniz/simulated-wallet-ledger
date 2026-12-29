package io.github.jmatheusmuniz.ledger.wallet;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class WalletRepository {

    private final JdbcClient jdbc;

    public WalletRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean insertIdempotencyKey(UUID userId, UUID key, String requestHash) {
        int rows = jdbc.sql("""
                insert into idempotency_key (user_id, key, request_hash)
                values (:userId, :key, :requestHash)
                on conflict (user_id, key) do nothing
                """)
                .param("userId", userId)
                .param("key", key)
                .param("requestHash", requestHash)
                .update();
        return rows == 1;
    }

    public Optional<IdempotencyRecord> findIdempotencyKey(UUID userId, UUID key) {
        return jdbc.sql("""
                select request_hash, transaction_id
                  from idempotency_key
                 where user_id = :userId
                   and key = :key
                """)
                .param("userId", userId)
                .param("key", key)
                .query((rs, rowNum) -> new IdempotencyRecord(
                        rs.getString("request_hash"),
                        rs.getObject("transaction_id", UUID.class)
                ))
                .optional();
    }

    public void linkIdempotencyKey(UUID userId, UUID key, UUID transactionId) {
        jdbc.sql("""
                update idempotency_key
                   set transaction_id = :transactionId
                 where user_id = :userId
                   and key = :key
                """)
                .param("transactionId", transactionId)
                .param("userId", userId)
                .param("key", key)
                .update();
    }

    public Optional<TransferResult> findTransferReceipt(UUID transactionId) {
        return jdbc.sql("""
                select t.id,
                       t.kind,
                       t.from_account_id,
                       t.to_account_id,
                       t.amount_cents,
                       t.description,
                       ef.balance_after_cents as from_balance_after_cents,
                       et.balance_after_cents as to_balance_after_cents,
                       t.created_at
                  from ledger_transaction t
                  join ledger_entry ef on ef.transaction_id = t.id and ef.account_id = t.from_account_id
                  join ledger_entry et on et.transaction_id = t.id and et.account_id = t.to_account_id
                 where t.id = :transactionId
                """)
                .param("transactionId", transactionId)
                .query((rs, rowNum) -> new TransferResult(
                        rs.getObject("id", UUID.class),
                        rs.getString("kind"),
                        rs.getLong("from_account_id"),
                        rs.getLong("to_account_id"),
                        Money.ofCents(rs.getLong("amount_cents")),
                        rs.getString("description"),
                        rs.getLong("from_balance_after_cents"),
                        rs.getLong("to_balance_after_cents"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()
                ))
                .optional();
    }

    public Optional<TransferReceiptView> findTransferReceiptForParticipant(
            UUID transactionId,
            long participantAccountId
    ) {
        return jdbc.sql("""
                select t.id,
                       coalesce(uf.handle, 'issuer') as from_handle,
                       uf.display_name as from_display_name,
                       coalesce(ut.handle, 'issuer') as to_handle,
                       ut.display_name as to_display_name,
                       t.amount_cents,
                       t.description,
                       ep.balance_after_cents,
                       t.created_at
                  from ledger_transaction t
                  join account af on af.id = t.from_account_id
                  left join app_user uf on uf.id = af.user_id
                  join account at on at.id = t.to_account_id
                  left join app_user ut on ut.id = at.user_id
                  join ledger_entry ep on ep.transaction_id = t.id and ep.account_id = :participantAccountId
                 where t.id = :transactionId
                   and (t.from_account_id = :participantAccountId or t.to_account_id = :participantAccountId)
                """)
                .param("transactionId", transactionId)
                .param("participantAccountId", participantAccountId)
                .query((rs, rowNum) -> new TransferReceiptView(
                        rs.getObject("id", UUID.class),
                        rs.getString("from_handle"),
                        rs.getString("from_display_name"),
                        rs.getString("to_handle"),
                        rs.getString("to_display_name"),
                        rs.getLong("amount_cents"),
                        rs.getString("description"),
                        rs.getLong("balance_after_cents"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()
                ))
                .optional();
    }

    public Map<Long, LockedAccount> lockAccountsInOrder(long firstAccountId, long secondAccountId) {
        long minId = Math.min(firstAccountId, secondAccountId);
        long maxId = Math.max(firstAccountId, secondAccountId);

        Map<Long, LockedAccount> accounts = new HashMap<>(2);
        jdbc.sql("""
                select id, user_id, kind, balance_cents
                  from account
                 where id in (:firstId, :secondId)
                 order by id
                   for update
                """)
                .param("firstId", minId)
                .param("secondId", maxId)
                .query((rs, rowNum) -> new LockedAccount(
                        rs.getLong("id"),
                        rs.getObject("user_id", UUID.class),
                        rs.getString("kind"),
                        rs.getLong("balance_cents")
                ))
                .list()
                .forEach(account -> accounts.put(account.id(), account));
        return accounts;
    }

    public long adjustBalance(long accountId, long deltaCents) {
        return jdbc.sql("""
                update account
                   set balance_cents = balance_cents + :delta
                 where id = :id
                returning balance_cents
                """)
                .param("delta", deltaCents)
                .param("id", accountId)
                .query(Long.class)
                .single();
    }

    public InsertedTransaction insertTransaction(
            String kind,
            long fromAccountId,
            long toAccountId,
            long amountCents,
            String description
    ) {
        return jdbc.sql("""
                insert into ledger_transaction (kind, from_account_id, to_account_id, amount_cents, description)
                values (:kind, :fromId, :toId, :amount, :description)
                returning id, created_at
                """)
                .param("kind", kind)
                .param("fromId", fromAccountId)
                .param("toId", toAccountId)
                .param("amount", amountCents)
                .param("description", description)
                .query((rs, rowNum) -> new InsertedTransaction(
                        rs.getObject("id", UUID.class),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()
                ))
                .single();
    }

    public void insertEntry(UUID transactionId, long accountId, long amountCents, long balanceAfterCents) {
        jdbc.sql("""
                insert into ledger_entry (transaction_id, account_id, amount_cents, balance_after_cents)
                values (:txId, :accountId, :amount, :balanceAfter)
                """)
                .param("txId", transactionId)
                .param("accountId", accountId)
                .param("amount", amountCents)
                .param("balanceAfter", balanceAfterCents)
                .update();
    }

    public record IdempotencyRecord(String requestHash, UUID transactionId) {
    }

    public record LockedAccount(long id, UUID userId, String kind, long balanceCents) {
    }

    public record InsertedTransaction(UUID id, Instant createdAt) {
    }
}
