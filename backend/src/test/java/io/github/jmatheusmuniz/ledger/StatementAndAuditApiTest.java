package io.github.jmatheusmuniz.ledger;

import io.github.jmatheusmuniz.ledger.audit.AuditService;
import io.github.jmatheusmuniz.ledger.audit.AuditSummaryView;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StatementAndAuditApiTest {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(1);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private AuditService auditService;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void resetDatabase() throws IOException {
        jdbc.sql("""
                truncate spring_session_attributes, spring_session,
                         app_user, account, ledger_transaction, ledger_entry,
                         idempotency_key, reconciliation restart identity
                """).update();
        String seedSql = new ClassPathResource("db/migration/V4__seed_issuer_and_contacts.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        jdbc.sql(seedSql).update();
    }

    @Test
    void statementRequiresAuthAndRejectsInvalidParams() throws Exception {
        mockMvc.perform(get("/api/statement"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("application/problem+json")));

        Cookie alice = signUpUser("alice", "Alice", "alice-secret-12");

        for (String query : new String[]{"limit=0", "limit=101", "before=0", "before=-1", "before=abc"}) {
            mockMvc.perform(get("/api/statement?" + query).cookie(alice))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("application/problem+json")));
        }
    }

    @Test
    void statementPaginatesByCursorMaintainsRunningBalanceAndIsolatesUsers() throws Exception {
        Cookie alice = signUpUser("alice", "Alice", "alice-secret-12");
        Cookie bob = signUpUser("bob", "Bob", "bob-secret-123");
        Cookie carla = signUpUser("carla_test", "Carla Test", "carla-secret-12");

        sendTransfer(alice, "bob", 10_000, "transfer-1");
        sendTransfer(bob, "alice", 2_500, "transfer-2");
        sendTransfer(alice, "bob", 5_000, "transfer-3");
        JsonNode incomingReceipt = sendTransfer(bob, "alice", 1_000, "transfer-4");
        JsonNode outgoingReceipt = sendTransfer(alice, "bob", 3_000, "transfer-5");

        List<JsonNode> collected = new ArrayList<>();
        Set<Long> seenIds = new HashSet<>();
        Long before = null;

        for (int pageIndex = 0; pageIndex < 3; pageIndex++) {
            String url = before == null ? "/api/statement?limit=2" : "/api/statement?limit=2&before=" + before;
            MvcResult res = mockMvc.perform(get(url).cookie(alice))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
            JsonNode items = root.get("items");
            assertEquals(2, items.size());

            for (JsonNode item : items) {
                long id = item.get("entryId").asLong();
                assertTrue(seenIds.add(id), "Duplicate entryId across pages: " + id);
                collected.add(item);
            }

            if (pageIndex < 2) {
                assertTrue(root.get("hasMore").asBoolean());
                before = root.get("nextBefore").asLong();
                assertEquals(items.get(1).get("entryId").asLong(), before);
            } else {
                assertFalse(root.get("hasMore").asBoolean());
                assertTrue(root.get("nextBefore").isNull());
            }
        }

        assertEquals(6, collected.size());
        for (int i = 0; i < collected.size() - 1; i++) {
            JsonNode newer = collected.get(i);
            JsonNode older = collected.get(i + 1);
            assertTrue(newer.get("entryId").asLong() > older.get("entryId").asLong());
            assertEquals(
                    older.get("balanceAfterCents").asLong() + newer.get("amountCents").asLong(),
                    newer.get("balanceAfterCents").asLong()
            );
        }

        JsonNode outgoing = collected.getFirst();
        assertEquals("TRANSFER", outgoing.get("kind").asString());
        assertEquals("bob", outgoing.get("counterpartyHandle").asString());
        assertEquals("Bob", outgoing.get("counterpartyDisplayName").asString());
        assertEquals(-3_000L, outgoing.get("amountCents").asLong());
        assertEquals("transfer-5", outgoing.get("description").asString());
        assertEquals(outgoingReceipt.get("createdAt").asString(), outgoing.get("createdAt").asString());

        JsonNode incoming = collected.get(1);
        assertEquals("TRANSFER", incoming.get("kind").asString());
        assertEquals("bob", incoming.get("counterpartyHandle").asString());
        assertEquals("Bob", incoming.get("counterpartyDisplayName").asString());
        assertEquals(1_000L, incoming.get("amountCents").asLong());
        assertEquals("transfer-4", incoming.get("description").asString());
        assertEquals(incomingReceipt.get("createdAt").asString(), incoming.get("createdAt").asString());

        JsonNode oldest = collected.getLast();
        assertEquals("INITIAL_CREDIT", oldest.get("kind").asString());
        assertEquals("issuer", oldest.get("counterpartyHandle").asString());
        assertTrue(oldest.get("counterpartyDisplayName").isNull());
        assertEquals(100_000L, oldest.get("amountCents").asLong());
        assertEquals(100_000L, oldest.get("balanceAfterCents").asLong());

        mockMvc.perform(get("/api/statement?limit=6").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(6))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.nextBefore").doesNotExist());

        long aliceMaxId = collected.getFirst().get("entryId").asLong();
        mockMvc.perform(get("/api/statement?before=" + aliceMaxId).cookie(carla))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].kind").value("INITIAL_CREDIT"))
                .andExpect(jsonPath("$.items[0].counterpartyHandle").value("issuer"))
                .andExpect(jsonPath("$.hasMore").value(false));
    }

    @Test
    void auditSummaryIsPublicCachedAndExposesOnlyAggregates() throws Exception {
        MvcResult first = mockMvc.perform(get("/api/audit/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.healthy").value(true))
                .andExpect(jsonPath("$.accounts").value(4))
                .andExpect(jsonPath("$.transactions").value(3))
                .andExpect(jsonPath("$.mismatchedAccounts").value(0))
                .andExpect(jsonPath("$.unbalancedTransactions").value(0))
                .andExpect(jsonPath("$.totalCents").value(0))
                .andReturn();

        String body = first.getResponse().getContentAsString();
        assertFalse(body.contains("ana"));
        assertFalse(body.contains("bruno"));
        assertFalse(body.contains("carla"));
        assertFalse(body.contains("Initial fictitious credit"));

        long firstId = objectMapper.readTree(body).get("reconciliationId").asLong();
        assertEquals(1L, jdbc.sql("select count(*) from reconciliation").query(Long.class).single());

        mockMvc.perform(get("/api/audit/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciliationId").value(firstId));
        assertEquals(1L, jdbc.sql("select count(*) from reconciliation").query(Long.class).single());
    }

    @Test
    void auditDetectsCorruptedAccountBalance() throws Exception {
        jdbc.sql("""
                update account
                   set balance_cents = balance_cents + 500
                 where user_id = (select id from app_user where handle = 'ana')
                """).update();

        mockMvc.perform(get("/api/audit/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.healthy").value(false))
                .andExpect(jsonPath("$.mismatchedAccounts").value(1))
                .andExpect(jsonPath("$.unbalancedTransactions").value(0))
                .andExpect(jsonPath("$.totalCents").value(500));
    }

    @Test
    void auditDetectsUnbalancedTransactionEvenWhenBalanceMatchesEntries() throws Exception {
        tx.executeWithoutResult(status -> {
            jdbc.sql("alter table ledger_transaction disable trigger transaction_balanced").update();
            jdbc.sql("alter table ledger_entry disable trigger entry_balanced").update();

            long anaId = jdbc.sql("""
                    select a.id from account a join app_user u on u.id = a.user_id where u.handle = 'ana'
                    """).query(Long.class).single();
            long brunoId = jdbc.sql("""
                    select a.id from account a join app_user u on u.id = a.user_id where u.handle = 'bruno'
                    """).query(Long.class).single();

            long brunoNewBalance = jdbc.sql("""
                    update account set balance_cents = balance_cents + 250 where id = :id returning balance_cents
                    """).param("id", brunoId).query(Long.class).single();

            UUID txId = jdbc.sql("""
                    insert into ledger_transaction (kind, from_account_id, to_account_id, amount_cents, description)
                    values ('TRANSFER', :fromId, :toId, 250, 'corrupted')
                    returning id
                    """).param("fromId", anaId).param("toId", brunoId).query(UUID.class).single();

            jdbc.sql("""
                    insert into ledger_entry (transaction_id, account_id, amount_cents, balance_after_cents)
                    values (:txId, :accountId, 250, :balanceAfter)
                    """)
                    .param("txId", txId)
                    .param("accountId", brunoId)
                    .param("balanceAfter", brunoNewBalance)
                    .update();

            jdbc.sql("alter table ledger_entry enable trigger entry_balanced").update();
            jdbc.sql("alter table ledger_transaction enable trigger transaction_balanced").update();
        });

        mockMvc.perform(get("/api/audit/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.healthy").value(false))
                .andExpect(jsonPath("$.mismatchedAccounts").value(0))
                .andExpect(jsonPath("$.unbalancedTransactions").value(1))
                .andExpect(jsonPath("$.totalCents").value(250));
    }

    @Test
    void auditHandlesEmptyDatabaseWithoutNullTotals() {
        jdbc.sql("""
                truncate spring_session_attributes, spring_session,
                         app_user, account, ledger_transaction, ledger_entry,
                         idempotency_key, reconciliation restart identity
                """).update();

        AuditSummaryView snapshot = auditService.getSummary();
        assertTrue(snapshot.healthy());
        assertEquals(0, snapshot.accounts());
        assertEquals(0L, snapshot.transactions());
        assertEquals(0, snapshot.mismatchedAccounts());
        assertEquals(0, snapshot.unbalancedTransactions());
        assertEquals(0L, snapshot.totalCents());
    }

    private Cookie signUpUser(String handle, String displayName, String password) throws Exception {
        String ip = nextIp();
        Cookie xsrf = fetchCsrf(ip, null);
        MvcResult result = mockMvc.perform(post("/api/users")
                        .cookie(xsrf)
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handle\":\"%s\",\"displayName\":\"%s\",\"password\":\"%s\"}"
                                .formatted(handle, displayName, password))
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        }))
                .andExpect(status().isCreated())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie("WALLET_SESSION");
        assertNotNull(cookie);
        return cookie;
    }

    private JsonNode sendTransfer(Cookie session, String toHandle, long amountCents, String description) throws Exception {
        Cookie xsrf = fetchCsrf(nextIp(), session);
        MvcResult result = mockMvc.perform(post("/api/transfers")
                        .cookie(session, xsrf)
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toHandle\":\"%s\",\"amountCents\":%d,\"description\":\"%s\"}"
                                .formatted(toHandle, amountCents, description)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private Cookie fetchCsrf(String ip, Cookie existingSession) throws Exception {
        var req = get("/api/csrf").with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
        if (existingSession != null) {
            req.cookie(existingSession);
        }
        MvcResult result = mockMvc.perform(req)
                .andExpect(status().isOk())
                .andReturn();
        Cookie xsrf = result.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(xsrf);
        return xsrf;
    }

    private String nextIp() {
        int n = IP_SEQ.getAndIncrement();
        return "10.1." + (n / 250) + "." + (n % 250 + 1);
    }
}
