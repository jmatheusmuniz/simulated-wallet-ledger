package io.github.jmatheusmuniz.ledger.wallet;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * INTENTIONALLY BROKEN — test-only baseline demonstrating lost updates and deadlocks without row locking.
 * Never use in production.
 */
final class NaiveTransferService {

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    NaiveTransferService(JdbcClient jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    void transfer(long fromAccountId, long toAccountId, long amountCents, String description) {
        tx.executeWithoutResult(status -> {
            long fromBalance = jdbc.sql("select balance_cents from account where id = :id")
                    .param("id", fromAccountId)
                    .query(Long.class)
                    .single();
            long toBalance = jdbc.sql("select balance_cents from account where id = :id")
                    .param("id", toAccountId)
                    .query(Long.class)
                    .single();

            if (fromBalance < amountCents) {
                throw new IllegalStateException("Insufficient funds");
            }

            long newFromBalance = fromBalance - amountCents;
            long newToBalance = toBalance + amountCents;

            jdbc.sql("update account set balance_cents = :balance where id = :id")
                    .param("balance", newFromBalance)
                    .param("id", fromAccountId)
                    .update();
            jdbc.sql("update account set balance_cents = :balance where id = :id")
                    .param("balance", newToBalance)
                    .param("id", toAccountId)
                    .update();

            UUID txId = jdbc.sql("""
                    insert into ledger_transaction (kind, from_account_id, to_account_id, amount_cents, description)
                    values ('TRANSFER', :fromId, :toId, :amount, :description)
                    returning id
                    """)
                    .param("fromId", fromAccountId)
                    .param("toId", toAccountId)
                    .param("amount", amountCents)
                    .param("description", description)
                    .query(UUID.class)
                    .single();

            jdbc.sql("""
                    insert into ledger_entry (transaction_id, account_id, amount_cents, balance_after_cents)
                    values (:txId, :accountId, :amount, :balanceAfter)
                    """)
                    .param("txId", txId)
                    .param("accountId", fromAccountId)
                    .param("amount", -amountCents)
                    .param("balanceAfter", newFromBalance)
                    .update();
            jdbc.sql("""
                    insert into ledger_entry (transaction_id, account_id, amount_cents, balance_after_cents)
                    values (:txId, :accountId, :amount, :balanceAfter)
                    """)
                    .param("txId", txId)
                    .param("accountId", toAccountId)
                    .param("amount", amountCents)
                    .param("balanceAfter", newToBalance)
                    .update();
        });
    }
}
