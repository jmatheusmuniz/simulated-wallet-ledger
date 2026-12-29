package io.github.jmatheusmuniz.ledger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.spa.index-location=classpath:/spa-test/index.html",
        "app.revision=abc123def456"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SpaServingAndCspTest {

    private static final Pattern NONCE_PATTERN = Pattern.compile("<app-root ngCspNonce=\"([^\"]+)\">");

    @Autowired
    private MockMvc mockMvc;

    @Test
    void spaRoutesReturnHtmlWithSingleStrictNonceCspAndNoStore() throws Exception {
        List<String> routes = List.of(
                "/",
                "/index.html",
                "/entrar",
                "/inicio",
                "/transferir",
                "/extrato",
                "/auditoria",
                "/comprovante/550e8400-e29b-41d4-a716-446655440000"
        );

        for (String route : routes) {
            MvcResult result = mockMvc.perform(get(route))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("text/html")))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                    .andExpect(header().string("X-App-Revision", "abc123def456"))
                    .andReturn();

            List<String> cspHeaders = result.getResponse().getHeaders("Content-Security-Policy");
            assertEquals(1, cspHeaders.size(), "Expected exactly one CSP header for " + route);
            String csp = cspHeaders.getFirst();
            assertFalse(csp.contains("unsafe-inline"), "CSP must not allow unsafe-inline for " + route);

            String body = result.getResponse().getContentAsString();
            Matcher matcher = NONCE_PATTERN.matcher(body);
            assertTrue(matcher.find(), "Missing ngCspNonce on <app-root> for " + route);
            String nonce = matcher.group(1);
            assertTrue(csp.contains("style-src 'self' 'nonce-" + nonce + "'"),
                    "CSP nonce must match HTML ngCspNonce for " + route);
        }
    }

    @Test
    void consecutiveSpaRequestsReceiveDistinctNonces() throws Exception {
        String first = extractNonce(mockMvc.perform(get("/")).andExpect(status().isOk()).andReturn());
        String second = extractNonce(mockMvc.perform(get("/")).andExpect(status().isOk()).andReturn());
        assertNotEquals(first, second);
    }

    @Test
    void apiAndActuatorRoutesRemainProtectedWithoutCspNonce() throws Exception {
        for (String route : List.of("/api/me", "/api/nonexistent", "/actuator/env")) {
            MvcResult result = mockMvc.perform(get(route))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("application/problem+json")))
                    .andReturn();

            List<String> cspHeaders = result.getResponse().getHeaders("Content-Security-Policy");
            assertEquals(1, cspHeaders.size(), "Expected one CSP header for " + route);
            assertFalse(cspHeaders.getFirst().contains("nonce-"),
                    "Non-HTML route should not include a CSP nonce: " + route);
            assertTrue(cspHeaders.getFirst().contains("default-src 'self'"));
        }
    }

    private String extractNonce(MvcResult result) throws Exception {
        Matcher matcher = NONCE_PATTERN.matcher(result.getResponse().getContentAsString());
        assertTrue(matcher.find());
        return matcher.group(1);
    }
}
