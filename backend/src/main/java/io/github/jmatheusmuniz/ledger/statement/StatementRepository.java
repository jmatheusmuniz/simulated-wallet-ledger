package io.github.jmatheusmuniz.ledger.statement;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public class StatementRepository {

    private static final String SELECT_COLUMNS = """
            select e.id as entry_id,
                   e.transaction_id,
                   t.kind,
                   case when t.from_account_id = :accountId
                        then coalesce(ut.handle, 'issuer')
                        else coalesce(uf.handle, 'issuer')
                   end as counterparty_handle,
                   case when t.from_account_id = :accountId
                        then ut.display_name
                        else uf.display_name
                   end as counterparty_display_name,
                   e.amount_cents,
                   e.balance_after_cents,
                   t.description,
                   t.created_at
              from ledger_entry e
              join ledger_transaction t on t.id = e.transaction_id
              join account af on af.id = t.from_account_id
              left join app_user uf on uf.id = af.user_id
              join account at on at.id = t.to_account_id
              left join app_user ut on ut.id = at.user_id
            """;

    private static final String LATEST_SQL = SELECT_COLUMNS + """
             where e.account_id = :accountId
             order by e.id desc
             limit :fetchLimit
            """;

    private static final String BEFORE_SQL = SELECT_COLUMNS + """
             where e.account_id = :accountId
               and e.id < :before
             order by e.id desc
             limit :fetchLimit
            """;

    private static final RowMapper<StatementEntryView> ROW_MAPPER = (rs, rowNum) -> new StatementEntryView(
            rs.getLong("entry_id"),
            rs.getObject("transaction_id", UUID.class),
            rs.getString("kind"),
            rs.getString("counterparty_handle"),
            rs.getString("counterparty_display_name"),
            rs.getLong("amount_cents"),
            rs.getLong("balance_after_cents"),
            rs.getString("description"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant()
    );

    private final JdbcClient jdbc;

    public StatementRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<StatementEntryView> findEntries(long accountId, Long beforeEntryId, int fetchLimit) {
        if (beforeEntryId == null) {
            return jdbc.sql(LATEST_SQL)
                    .param("accountId", accountId)
                    .param("fetchLimit", fetchLimit)
                    .query(ROW_MAPPER)
                    .list();
        }
        return jdbc.sql(BEFORE_SQL)
                .param("accountId", accountId)
                .param("before", beforeEntryId)
                .param("fetchLimit", fetchLimit)
                .query(ROW_MAPPER)
                .list();
    }
}
