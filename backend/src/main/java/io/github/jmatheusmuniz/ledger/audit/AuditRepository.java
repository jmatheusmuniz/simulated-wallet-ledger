package io.github.jmatheusmuniz.ledger.audit;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

@Repository
public class AuditRepository {

    private static final String INSERT_RECONCILIATION_SQL = """
            insert into reconciliation (accounts, transactions, mismatched_accounts, unbalanced_transactions, total_cents)
            select
              (select count(*) from account),
              (select count(*) from ledger_transaction),
              (select count(*)
                 from account a
                 left join (
                   select account_id, sum(amount_cents) as ledger_sum
                     from ledger_entry
                    group by account_id
                 ) e on e.account_id = a.id
                where a.balance_cents <> coalesce(e.ledger_sum, 0)),
              (select count(*)
                 from ledger_transaction t
                 left join (
                   select e.transaction_id,
                          count(*) as entry_count,
                          count(*) filter (
                            where (e.account_id = lt.from_account_id and e.amount_cents = -lt.amount_cents)
                               or (e.account_id = lt.to_account_id   and e.amount_cents =  lt.amount_cents)
                          ) as valid_entry_count,
                          sum(e.amount_cents) as entry_sum
                     from ledger_entry e
                     join ledger_transaction lt on lt.id = e.transaction_id
                    group by e.transaction_id
                 ) agg on agg.transaction_id = t.id
                where coalesce(agg.entry_count, 0) <> 2
                   or coalesce(agg.valid_entry_count, 0) <> 2
                   or coalesce(agg.entry_sum, 1) <> 0),
              (select coalesce(sum(balance_cents), 0) from account)
            returning id, executed_at, accounts, transactions, mismatched_accounts, unbalanced_transactions, total_cents
            """;

    private static final String FIND_LATEST_SQL = """
            select id, executed_at, accounts, transactions, mismatched_accounts, unbalanced_transactions, total_cents
              from reconciliation
             order by id desc
             limit 1
            """;

    private static final RowMapper<AuditSummaryView> ROW_MAPPER = (rs, rowNum) -> AuditSummaryView.from(
            rs.getLong("id"),
            rs.getObject("executed_at", OffsetDateTime.class).toInstant(),
            rs.getInt("accounts"),
            rs.getLong("transactions"),
            rs.getInt("mismatched_accounts"),
            rs.getInt("unbalanced_transactions"),
            rs.getLong("total_cents")
    );

    private final JdbcClient jdbc;

    public AuditRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public AuditSummaryView insertReconciliation() {
        return jdbc.sql(INSERT_RECONCILIATION_SQL)
                .query(ROW_MAPPER)
                .single();
    }

    public Optional<AuditSummaryView> findLatest() {
        return jdbc.sql(FIND_LATEST_SQL)
                .query(ROW_MAPPER)
                .optional();
    }
}
