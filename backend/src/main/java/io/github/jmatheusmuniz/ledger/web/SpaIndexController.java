package io.github.jmatheusmuniz.ledger.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

@Controller
public class SpaIndexController {

    public static final String CSP_NONCE_ATTRIBUTE = "wallet.csp.nonce";
    private static final String APP_ROOT_TAG = "<app-root>";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final MediaType HTML_UTF8 = new MediaType("text", "html", StandardCharsets.UTF_8);

    private final Resource indexResource;
    private final String appRevision;
    private volatile String cachedTemplate;

    public SpaIndexController(
            @Value("${app.spa.index-location:classpath:/static/index.html}") Resource indexResource,
            @Value("${app.revision:}") String appRevision
    ) {
        this.indexResource = indexResource;
        this.appRevision = appRevision == null ? "" : appRevision.trim();
    }

    @GetMapping({
            "/",
            "/index.html",
            "/entrar",
            "/inicio",
            "/transferir",
            "/extrato",
            "/auditoria",
            "/comprovante/{id}"
    })
    public ResponseEntity<String> index(HttpServletRequest request) throws IOException {
        String template = loadTemplate();
        if (template == null) {
            return ResponseEntity.notFound().build();
        }
        String nonce = generateNonce();
        request.setAttribute(CSP_NONCE_ATTRIBUTE, nonce);
        String html = template.replace(APP_ROOT_TAG, "<app-root ngCspNonce=\"" + nonce + "\">");
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                .contentType(HTML_UTF8)
                .cacheControl(CacheControl.noStore());
        if (!appRevision.isEmpty()) {
            response.header("X-App-Revision", appRevision);
        }
        return response.body(html);
    }

    private String loadTemplate() throws IOException {
        String existing = cachedTemplate;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (cachedTemplate != null) {
                return cachedTemplate;
            }
            if (!indexResource.exists()) {
                return null;
            }
            String loaded = indexResource.getContentAsString(StandardCharsets.UTF_8);
            if (!loaded.contains(APP_ROOT_TAG)) {
                throw new IllegalStateException("SPA index.html is missing <app-root> mount element");
            }
            cachedTemplate = loaded;
            return loaded;
        }
    }

    private String generateNonce() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
