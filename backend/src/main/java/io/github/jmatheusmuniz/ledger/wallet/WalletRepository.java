package io.github.jmatheusmuniz.ledger.wallet;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Repository
public class WalletRepository {

    private final JdbcClient jdbc;

    public WalletRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Map<Long, LockedAccount> lockAccountsInOrder(long firstAccountId, long secondAccountId) {
        long minId = Math.min(firstAccountId, secondAccountId);
        long maxId = Math.max(firstAccountId, secondAccountId);

        Map<Long, LockedAccount> accounts = new HashMap<>(2);
        jdbc.sql("""
                select id, kind, balance_cents
                  from account
                 where id in (:firstId, :secondId)
                 order by id
                   for update
                """)
                .param("firstId", minId)
                .param("secondId", maxId)
                .query((rs, rowNum) -> new LockedAccount(
                        rs.getLong("id"),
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

    public record LockedAccount(long id, String kind, long balanceCents) {
    }

    public record InsertedTransaction(UUID id, Instant createdAt) {
    }
}
