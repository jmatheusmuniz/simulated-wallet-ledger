package io.github.jmatheusmuniz.ledger.audit;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

@Repository
public class AuditRepository {

    private static final String INSERT_RECONCILIATION_SQL = """
            insert into reconciliation
              (executed_at, accounts, transactions, mismatched_accounts, unbalanced_transactions, total_cents)
            select
              :executedAt,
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
              (select count(*) from (
                 select t.id
                   from ledger_transaction t
                   left join ledger_entry e on e.transaction_id = t.id
                  group by t.id, t.from_account_id, t.to_account_id, t.amount_cents
                 having count(e.id) <> 2
                     or count(*) filter (
                          where (e.account_id = t.from_account_id and e.amount_cents = -t.amount_cents)
                             or (e.account_id = t.to_account_id   and e.amount_cents =  t.amount_cents)
                        ) <> 2
                     or coalesce(sum(e.amount_cents), 1) <> 0
               ) unbalanced),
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

    public AuditSummaryView insertReconciliation(Instant executedAt) {
        return jdbc.sql(INSERT_RECONCILIATION_SQL)
                .param("executedAt", OffsetDateTime.ofInstant(executedAt, ZoneOffset.UTC))
                .query(ROW_MAPPER)
                .single();
    }

    public Optional<AuditSummaryView> findLatest() {
        return jdbc.sql(FIND_LATEST_SQL)
                .query(ROW_MAPPER)
                .optional();
    }
}
