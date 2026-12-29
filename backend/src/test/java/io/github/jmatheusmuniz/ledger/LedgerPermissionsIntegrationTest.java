package io.github.jmatheusmuniz.ledger;

import io.github.jmatheusmuniz.ledger.audit.AuditRepository;
import io.github.jmatheusmuniz.ledger.audit.AuditSummaryView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LedgerPermissionsIntegrationTest {

    private static final String APP_ROLE = "wallet_app";
    private static final String APP_PASSWORD = "wallet_app_test_pass";
    private static final String PERMISSION_DENIED_SQL_STATE = "42501";

    @Autowired
    private JdbcClient ownerJdbc;

    @Autowired
    private PostgreSQLContainer postgres;

    @BeforeEach
    void prepareRoleAndCleanTables() throws IOException {
        ownerJdbc.sql("""
                do $$
                begin
                  if not exists (select 1 from pg_roles where rolname = 'wallet_app') then
                    create role wallet_app login password 'wallet_app_test_pass';
                  end if;
                end $$;
                """).update();

        String grantsSql = Files.readString(Path.of("../db/grants.sql"));
        Arrays.stream(grantsSql.split(";"))
                .map(String::trim)
                .filter(s -> !s.isEmpty() && s.lines().anyMatch(line -> {
                    String trimmed = line.trim();
                    return !trimmed.isEmpty() && !trimmed.startsWith("--");
                }))
                .forEach(statement -> ownerJdbc.sql(statement).update());

        ownerJdbc.sql("""
                truncate app_user, account, ledger_transaction, ledger_entry,
                         idempotency_key, reconciliation restart identity
                """).update();
    }

    @Test
    void walletAppCanPerformAllowedLedgerOperations() throws SQLException {
        try (Connection conn = openAppConnection()) {
            conn.setAutoCommit(false);

            UUID userId = insertReturningUuid(conn,
                    "insert into app_user (handle, display_name) values ('ana', 'Ana') returning id");
            long issuerId = insertReturningLong(conn,
                    "insert into account (kind) values ('ISSUER') returning id");
            long anaId = insertReturningLong(conn,
                    "insert into account (user_id, kind) values (?, 'CUSTOMER') returning id", userId);

            try (PreparedStatement updateIssuer = conn.prepareStatement(
                    "update account set balance_cents = balance_cents - 1000 where id = ?")) {
                updateIssuer.setLong(1, issuerId);
                assertEquals(1, updateIssuer.executeUpdate());
            }
            try (PreparedStatement updateAna = conn.prepareStatement(
                    "update account set balance_cents = balance_cents + 1000 where id = ?")) {
                updateAna.setLong(1, anaId);
                assertEquals(1, updateAna.executeUpdate());
            }

            UUID key = UUID.randomUUID();
            String hash = "a".repeat(64);
            try (PreparedStatement insertKey = conn.prepareStatement(
                    "insert into idempotency_key (user_id, key, request_hash) values (?, ?, ?)")) {
                insertKey.setObject(1, userId);
                insertKey.setObject(2, key);
                insertKey.setString(3, hash);
                assertEquals(1, insertKey.executeUpdate());
            }

            UUID txId = insertReturningUuid(conn,
                    "insert into ledger_transaction (kind, from_account_id, to_account_id, amount_cents) "
                            + "values ('INITIAL_CREDIT', ?, ?, 1000) returning id", issuerId, anaId);
            try (PreparedStatement insertEntry = conn.prepareStatement(
                    "insert into ledger_entry (transaction_id, account_id, amount_cents, balance_after_cents) "
                            + "values (?, ?, ?, ?)")) {
                insertEntry.setObject(1, txId);
                insertEntry.setLong(2, issuerId);
                insertEntry.setLong(3, -1000L);
                insertEntry.setLong(4, -1000L);
                assertEquals(1, insertEntry.executeUpdate());

                insertEntry.setObject(1, txId);
                insertEntry.setLong(2, anaId);
                insertEntry.setLong(3, 1000L);
                insertEntry.setLong(4, 1000L);
                assertEquals(1, insertEntry.executeUpdate());
            }

            try (PreparedStatement linkKey = conn.prepareStatement(
                    "update idempotency_key set transaction_id = ? where user_id = ? and key = ?")) {
                linkKey.setObject(1, txId);
                linkKey.setObject(2, userId);
                linkKey.setObject(3, key);
                assertEquals(1, linkKey.executeUpdate());
            }

            try (Statement stmt = conn.createStatement()) {
                assertEquals(1, stmt.executeUpdate("""
                        insert into reconciliation (accounts, transactions, mismatched_accounts, unbalanced_transactions, total_cents)
                        values (2, 1, 0, 0, 0)
                        """));
            }

            conn.commit();

            AuditRepository auditRepository = new AuditRepository(
                    JdbcClient.create(new SingleConnectionDataSource(conn, true)));
            AuditSummaryView snapshot = auditRepository.insertReconciliation(Instant.now());
            assertTrue(snapshot.healthy());
            assertEquals(2, snapshot.accounts());
            assertEquals(1L, snapshot.transactions());
            assertEquals(0, snapshot.mismatchedAccounts());
            assertEquals(0, snapshot.unbalancedTransactions());
            assertEquals(0L, snapshot.totalCents());
            conn.commit();
        }
    }

    @Test
    void walletAppCanManageSpringSessionTables() throws SQLException {
        String primaryId = UUID.randomUUID().toString();
        String sessionId = UUID.randomUUID().toString();
        try (Connection conn = openAppConnection();
             PreparedStatement insertSession = conn.prepareStatement("""
                     insert into spring_session
                       (primary_id, session_id, creation_time, last_access_time, max_inactive_interval, expiry_time, principal_name)
                     values (?, ?, 1, 1, 1800, 1801, 'ana')
                     """);
             PreparedStatement updateSession = conn.prepareStatement(
                     "update spring_session set last_access_time = 2 where primary_id = ?");
             PreparedStatement insertAttr = conn.prepareStatement("""
                     insert into spring_session_attributes (session_primary_id, attribute_name, attribute_bytes)
                     values (?, 'attr', ?)
                     """);
             PreparedStatement deleteSession = conn.prepareStatement(
                     "delete from spring_session where primary_id = ?")) {
            insertSession.setString(1, primaryId);
            insertSession.setString(2, sessionId);
            assertEquals(1, insertSession.executeUpdate());

            insertAttr.setString(1, primaryId);
            insertAttr.setBytes(2, new byte[]{1, 2, 3});
            assertEquals(1, insertAttr.executeUpdate());

            updateSession.setString(1, primaryId);
            assertEquals(1, updateSession.executeUpdate());

            deleteSession.setString(1, primaryId);
            assertEquals(1, deleteSession.executeUpdate());
        }
    }

    @Test
    void walletAppCannotMutateHistoryOrRestrictedColumns() throws SQLException {
        try (Connection conn = openAppConnection();
             Statement stmt = conn.createStatement()) {
            assertPermissionDenied(stmt, "update account set kind = 'ISSUER'");
            assertPermissionDenied(stmt, "update ledger_entry set amount_cents = 0");
            assertPermissionDenied(stmt, "delete from ledger_entry");
            assertPermissionDenied(stmt, "delete from ledger_transaction");
            assertPermissionDenied(stmt, "delete from app_user");
            assertPermissionDenied(stmt, "truncate ledger_entry");
            assertPermissionDenied(stmt, "update reconciliation set total_cents = 0");
            assertPermissionDenied(stmt, "delete from reconciliation");
        }
    }

    @Test
    void ownerResetScriptWipesDemoDataAndRestoresBalancedSeed() throws Exception {
        String resetSql = Files.readString(Path.of("../db/reset-demo.sql"));
        ownerJdbc.sql("insert into app_user (handle, display_name) values ('demo_temp', 'Temp')").update();
        ownerJdbc.sql("""
                insert into spring_session
                  (primary_id, session_id, creation_time, last_access_time, max_inactive_interval, expiry_time, principal_name)
                values ('p1', 's1', 1, 1, 1800, 1801, 'demo_temp')
                """).update();

        try (Connection conn = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             Statement stmt = conn.createStatement()) {
            stmt.execute(resetSql);
        }

        assertEquals(0L, ownerJdbc.sql("select count(*) from spring_session").query(Long.class).single());
        assertEquals(3L, ownerJdbc.sql("select count(*) from app_user").query(Long.class).single());
        assertEquals(0L, ownerJdbc.sql("select count(*) from app_user where handle = 'demo_temp'")
                .query(Long.class).single());

        AuditSummaryView snapshot = new AuditRepository(ownerJdbc).insertReconciliation(Instant.now());
        assertTrue(snapshot.healthy());
        assertEquals(4, snapshot.accounts());
        assertEquals(3L, snapshot.transactions());
        assertEquals(0, snapshot.mismatchedAccounts());
        assertEquals(0, snapshot.unbalancedTransactions());
        assertEquals(0L, snapshot.totalCents());
    }

    private Connection openAppConnection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), APP_ROLE, APP_PASSWORD);
    }

    private void assertPermissionDenied(Statement stmt, String sql) {
        SQLException ex = assertThrows(SQLException.class, () -> stmt.execute(sql),
                "Expected permission denied for SQL: " + sql);
        assertEquals(PERMISSION_DENIED_SQL_STATE, ex.getSQLState(),
                "Expected SQLState 42501 for SQL: " + sql + ", got: " + ex.getMessage());
    }

    private UUID insertReturningUuid(Connection conn, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private long insertReturningLong(Connection conn, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private void bind(PreparedStatement ps, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, params[i]);
        }
    }
}
