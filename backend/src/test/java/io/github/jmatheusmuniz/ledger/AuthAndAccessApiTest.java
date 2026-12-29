package io.github.jmatheusmuniz.ledger;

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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.rate-limit.auth-max-requests=5")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthAndAccessApiTest {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(1);
    private static final Pattern TRANSACTION_ID_PATTERN =
            Pattern.compile("\"transactionId\"\\s*:\\s*\"([0-9a-f\\-]{36})\"");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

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
    void demoSessionRequiresCsrfPersistsInJdbcAndSetsSafeCookies() throws Exception {
        String ip = nextIp();

        mockMvc.perform(post("/api/demo-sessions").with(req -> {
                    req.setRemoteAddr(ip);
                    return req;
                }))
                .andExpect(status().isForbidden())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, org.hamcrest.Matchers.containsString("application/problem+json")));

        SessionCookies csrf = fetchCsrf(ip, null);
        assertFalse(csrf.xsrfCookie().isHttpOnly());

        MvcResult result = mockMvc.perform(post("/api/demo-sessions")
                        .cookie(csrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", csrf.xsrfCookie().getValue())
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        }))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.balanceCents").value(100_000))
                .andExpect(jsonPath("$.demo").value(true))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().exists("Content-Security-Policy"))
                .andReturn();

        MockHttpServletResponse response = result.getResponse();
        Cookie sessionCookie = response.getCookie("WALLET_SESSION");
        assertNotNull(sessionCookie);
        assertTrue(sessionCookie.isHttpOnly());
        assertFalse(sessionCookie.getSecure());
        assertEquals("Lax", sessionCookie.getAttribute("SameSite"));
        assertXsrfCookieCleared(response);
        assertEquals(1L, jdbc.sql("select count(*) from spring_session").query(Long.class).single());

        mockMvc.perform(get("/api/me").cookie(sessionCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceCents").value(100_000))
                .andExpect(jsonPath("$.demo").value(true));

        mockMvc.perform(get("/api/contacts").cookie(sessionCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].handle").value("ana"))
                .andExpect(jsonPath("$[1].handle").value("bruno"))
                .andExpect(jsonPath("$[2].handle").value("carla"));

        mockMvc.perform(get("/api/recipients/ana").cookie(sessionCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Ana"));

        mockMvc.perform(get("/api/recipients/ghost").cookie(sessionCookie))
                .andExpect(status().isNotFound());
    }

    @Test
    void signUpSignOutAndSignInEnforcePasswordPolicyAndUniformAuthErrors() throws Exception {
        String ip = nextIp();
        SessionCookies csrf = fetchCsrf(ip, null);

        mockMvc.perform(post("/api/users")
                        .cookie(csrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", csrf.xsrfCookie().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handle\":\"alice\",\"displayName\":\"Alice\",\"password\":\"short12345\"}")
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        }))
                .andExpect(status().isBadRequest());

        MvcResult signUp = mockMvc.perform(post("/api/users")
                        .cookie(csrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", csrf.xsrfCookie().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handle\":\"alice\",\"displayName\":\"Alice\",\"password\":\"correct-horse-12\"}")
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        }))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.handle").value("alice"))
                .andExpect(jsonPath("$.balanceCents").value(100_000))
                .andExpect(jsonPath("$.demo").value(false))
                .andReturn();

        Cookie aliceSession = signUp.getResponse().getCookie("WALLET_SESSION");
        assertNotNull(aliceSession);
        assertXsrfCookieCleared(signUp.getResponse());

        SessionCookies dupCsrf = fetchCsrf(ip, null);
        mockMvc.perform(post("/api/users")
                        .cookie(dupCsrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", dupCsrf.xsrfCookie().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handle\":\"alice\",\"displayName\":\"Alice2\",\"password\":\"correct-horse-12\"}")
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        }))
                .andExpect(status().isConflict());

        SessionCookies logoutCsrf = fetchCsrf(ip, aliceSession);
        MvcResult signOut = mockMvc.perform(delete("/api/session")
                        .cookie(aliceSession, logoutCsrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", logoutCsrf.xsrfCookie().getValue()))
                .andExpect(status().isNoContent())
                .andReturn();
        assertXsrfCookieCleared(signOut.getResponse());

        mockMvc.perform(get("/api/me").cookie(aliceSession))
                .andExpect(status().isUnauthorized());

        String ipErrors = nextIp();
        SessionCookies errorCsrf = fetchCsrf(ipErrors, null);
        for (String payload : new String[]{
                "{\"handle\":\"alice\",\"password\":\"wrong-password-12\"}",
                "{\"handle\":\"unknown_user\",\"password\":\"wrong-password-12\"}",
                "{\"handle\":\"ana\",\"password\":\"wrong-password-12\"}"
        }) {
            mockMvc.perform(post("/api/session")
                            .cookie(errorCsrf.xsrfCookie())
                            .header("X-XSRF-TOKEN", errorCsrf.xsrfCookie().getValue())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload)
                            .with(req -> {
                                req.setRemoteAddr(ipErrors);
                                return req;
                            }))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("Invalid credentials"));
        }

        MvcResult signIn = mockMvc.perform(post("/api/session")
                        .cookie(errorCsrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", errorCsrf.xsrfCookie().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handle\":\"alice\",\"password\":\"correct-horse-12\"}")
                        .with(req -> {
                            req.setRemoteAddr(ipErrors);
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.handle").value("alice"))
                .andReturn();

        Cookie newSession = signIn.getResponse().getCookie("WALLET_SESSION");
        assertNotNull(newSession);
        assertNotEquals(aliceSession.getValue(), newSession.getValue());
        assertXsrfCookieCleared(signIn.getResponse());
    }

    @Test
    void rotatesActiveSessionIdAndRejectsReservedHandlesAndOverlongPasswords() throws Exception {
        String ip = nextIp();
        SessionCookies csrf = fetchCsrf(ip, null);

        for (String reserved : new String[]{"demo_attacker", "issuer"}) {
            mockMvc.perform(post("/api/users")
                            .cookie(csrf.xsrfCookie())
                            .header("X-XSRF-TOKEN", csrf.xsrfCookie().getValue())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"handle\":\"%s\",\"displayName\":\"Bad\",\"password\":\"valid-secret-12\"}"
                                    .formatted(reserved))
                            .with(req -> {
                                req.setRemoteAddr(ip);
                                return req;
                            }))
                    .andExpect(status().isBadRequest());
        }

        String exact72 = "a".repeat(72);
        String over72 = exact72 + "x";

        mockMvc.perform(post("/api/users")
                        .cookie(csrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", csrf.xsrfCookie().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handle\":\"boundary\",\"displayName\":\"Boundary\",\"password\":\"%s\"}"
                                .formatted(over72))
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        }))
                .andExpect(status().isBadRequest());

        MvcResult signUp = mockMvc.perform(post("/api/users")
                        .cookie(csrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", csrf.xsrfCookie().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handle\":\"boundary\",\"displayName\":\"Boundary\",\"password\":\"%s\"}"
                                .formatted(exact72))
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        }))
                .andExpect(status().isCreated())
                .andReturn();
        Cookie initialSession = signUp.getResponse().getCookie("WALLET_SESSION");
        assertNotNull(initialSession);
        assertXsrfCookieCleared(signUp.getResponse());

        String signInIp = nextIp();
        SessionCookies signInCsrf = fetchCsrf(signInIp, initialSession);
        mockMvc.perform(post("/api/session")
                        .cookie(initialSession, signInCsrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", signInCsrf.xsrfCookie().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handle\":\"boundary\",\"password\":\"%s\"}".formatted(over72))
                        .with(req -> {
                            req.setRemoteAddr(signInIp);
                            return req;
                        }))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid credentials"));

        MvcResult rotated = mockMvc.perform(post("/api/session")
                        .cookie(initialSession, signInCsrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", signInCsrf.xsrfCookie().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handle\":\"boundary\",\"password\":\"%s\"}".formatted(exact72))
                        .with(req -> {
                            req.setRemoteAddr(signInIp);
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.handle").value("boundary"))
                .andReturn();

        Cookie rotatedSession = rotated.getResponse().getCookie("WALLET_SESSION");
        assertNotNull(rotatedSession);
        assertNotEquals(initialSession.getValue(), rotatedSession.getValue());
        assertXsrfCookieCleared(rotated.getResponse());

        mockMvc.perform(get("/api/me").cookie(initialSession))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/me").cookie(rotatedSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.handle").value("boundary"));
    }

    @Test
    void setsSecureCookieFlagAutomaticallyFromRequestScheme() throws Exception {
        String ip = nextIp();
        SessionCookies csrf = fetchCsrf(ip, null);

        MvcResult httpsResult = mockMvc.perform(post("/api/demo-sessions")
                        .cookie(csrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", csrf.xsrfCookie().getValue())
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            req.setSecure(true);
                            return req;
                        }))
                .andExpect(status().isCreated())
                .andReturn();
        Cookie secureCookie = httpsResult.getResponse().getCookie("WALLET_SESSION");
        assertNotNull(secureCookie);
        assertTrue(secureCookie.getSecure());
    }

    @Test
    void blocksThirdPartyFromReadingAnotherUsersReceiptAndHandlesIdempotency() throws Exception {
        Cookie aliceSession = signUpUser("alice", "Alice", "alice-secret-12");
        Cookie carlaSession = signUpUser("carla_user", "Carla User", "carla-secret-12");
        Cookie intruderSession = signUpUser("intruder", "Intruder", "intruder-pass-12");

        String ip = nextIp();
        SessionCookies aliceCsrf = fetchCsrf(ip, aliceSession);
        UUID idempotencyKey = UUID.randomUUID();
        String body = "{\"toHandle\":\"carla_user\",\"amountCents\":25000,\"description\":\"dinner\"}";

        mockMvc.perform(post("/api/transfers")
                        .cookie(aliceSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/transfers")
                        .cookie(aliceSession, aliceCsrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", aliceCsrf.xsrfCookie().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        MvcResult created = mockMvc.perform(post("/api/transfers")
                        .cookie(aliceSession, aliceCsrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", aliceCsrf.xsrfCookie().getValue())
                        .header("Idempotency-Key", idempotencyKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.amountCents").value(25_000))
                .andExpect(jsonPath("$.balanceAfterCents").value(75_000))
                .andReturn();

        String txId = extractTransactionId(created.getResponse().getContentAsString());

        mockMvc.perform(post("/api/transfers")
                        .cookie(aliceSession, aliceCsrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", aliceCsrf.xsrfCookie().getValue())
                        .header("Idempotency-Key", idempotencyKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.transactionId").value(txId));

        mockMvc.perform(post("/api/transfers")
                        .cookie(aliceSession, aliceCsrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", aliceCsrf.xsrfCookie().getValue())
                        .header("Idempotency-Key", idempotencyKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toHandle\":\"carla_user\",\"amountCents\":30000,\"description\":\"dinner\"}"))
                .andExpect(status().is(422));

        mockMvc.perform(post("/api/transfers")
                        .cookie(aliceSession, aliceCsrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", aliceCsrf.xsrfCookie().getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toHandle\":\"carla_user\",\"amountCents\":999999,\"description\":\"too much\"}"))
                .andExpect(status().is(422));

        mockMvc.perform(get("/api/transfers/" + txId).cookie(aliceSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fromHandle").value("alice"))
                .andExpect(jsonPath("$.toHandle").value("carla_user"))
                .andExpect(jsonPath("$.balanceAfterCents").value(75_000));

        mockMvc.perform(get("/api/transfers/" + txId).cookie(carlaSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fromHandle").value("alice"))
                .andExpect(jsonPath("$.toHandle").value("carla_user"))
                .andExpect(jsonPath("$.balanceAfterCents").value(125_000));

        mockMvc.perform(get("/api/transfers/" + txId).cookie(intruderSession))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/transfers/" + txId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rateLimitsAuthEndpointsWith429ProblemDetails() throws Exception {
        String ip = nextIp();
        SessionCookies csrf = fetchCsrf(ip, null);

        for (int i = 0; i < 5; i++) {
            int spoofedOctet = 10 + i;
            mockMvc.perform(post("/api/demo-sessions")
                            .cookie(csrf.xsrfCookie())
                            .header("X-XSRF-TOKEN", csrf.xsrfCookie().getValue())
                            .header("X-Forwarded-For", "203.0.113." + spoofedOctet)
                            .with(req -> {
                                req.setRemoteAddr(ip);
                                return req;
                            }))
                    .andExpect(status().isCreated());
        }

        mockMvc.perform(post("/api/demo-sessions")
                        .cookie(csrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", csrf.xsrfCookie().getValue())
                        .header("X-Forwarded-For", "203.0.113.99")
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, org.hamcrest.Matchers.containsString("application/problem+json")));
    }

    private void assertXsrfCookieCleared(MockHttpServletResponse response) {
        Cookie xsrfCookie = response.getCookie("XSRF-TOKEN");
        assertNotNull(xsrfCookie);
        assertEquals(0, xsrfCookie.getMaxAge());
        assertTrue(xsrfCookie.getValue() == null || xsrfCookie.getValue().isEmpty());
    }

    private Cookie signUpUser(String handle, String displayName, String password) throws Exception {
        String ip = nextIp();
        SessionCookies csrf = fetchCsrf(ip, null);
        MvcResult result = mockMvc.perform(post("/api/users")
                        .cookie(csrf.xsrfCookie())
                        .header("X-XSRF-TOKEN", csrf.xsrfCookie().getValue())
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

    private SessionCookies fetchCsrf(String ip, Cookie existingSession) throws Exception {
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
        Cookie xsrfCookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(xsrfCookie);
        return new SessionCookies(xsrfCookie);
    }

    private String extractTransactionId(String json) {
        Matcher matcher = TRANSACTION_ID_PATTERN.matcher(json);
        assertTrue(matcher.find(), "Expected transactionId in response: " + json);
        return matcher.group(1);
    }

    private String nextIp() {
        int n = IP_SEQ.getAndIncrement();
        return "10.0." + (n / 250) + "." + (n % 250 + 1);
    }

    private record SessionCookies(Cookie xsrfCookie) {
    }
}
