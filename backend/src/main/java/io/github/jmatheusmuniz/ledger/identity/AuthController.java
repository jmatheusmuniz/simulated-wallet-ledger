package io.github.jmatheusmuniz.ledger.identity;

import io.github.jmatheusmuniz.ledger.security.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class AuthController {

    private final IdentityService identityService;
    private final SecurityContextRepository securityContextRepository;
    private final CsrfTokenRepository csrfTokenRepository;
    private final RateLimiter rateLimiter;
    private final int authMaxRequests;
    private final int recipientMaxRequests;

    public AuthController(
            IdentityService identityService,
            SecurityContextRepository securityContextRepository,
            CsrfTokenRepository csrfTokenRepository,
            RateLimiter rateLimiter,
            @Value("${app.rate-limit.auth-max-requests:20}") int authMaxRequests,
            @Value("${app.rate-limit.recipient-max-requests:60}") int recipientMaxRequests
    ) {
        this.identityService = identityService;
        this.securityContextRepository = securityContextRepository;
        this.csrfTokenRepository = csrfTokenRepository;
        this.rateLimiter = rateLimiter;
        this.authMaxRequests = authMaxRequests;
        this.recipientMaxRequests = recipientMaxRequests;
    }

    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken csrfToken) {
        return Map.of(
                "token", csrfToken.getToken(),
                "headerName", csrfToken.getHeaderName()
        );
    }

    @PostMapping("/demo-sessions")
    public ResponseEntity<IdentityRepository.UserProfile> createDemoSession(
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        rateLimiter.check("auth", request.getRemoteAddr(), authMaxRequests);
        AuthenticatedUser user = identityService.createDemoUser();
        establishSession(user, request, response);
        return ResponseEntity.status(HttpStatus.CREATED).body(identityService.getProfile(user.userId()));
    }

    @PostMapping("/users")
    public ResponseEntity<IdentityRepository.UserProfile> signUp(
            @RequestBody SignUpRequest body,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        rateLimiter.check("auth", request.getRemoteAddr(), authMaxRequests);
        AuthenticatedUser user = identityService.signUp(body.handle(), body.displayName(), body.password());
        establishSession(user, request, response);
        return ResponseEntity.status(HttpStatus.CREATED).body(identityService.getProfile(user.userId()));
    }

    @PostMapping("/session")
    public IdentityRepository.UserProfile signIn(
            @RequestBody SignInRequest body,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        rateLimiter.check("auth", request.getRemoteAddr(), authMaxRequests);
        AuthenticatedUser user = identityService.authenticate(body.handle(), body.password());
        establishSession(user, request, response);
        return identityService.getProfile(user.userId());
    }

    @DeleteMapping("/session")
    public ResponseEntity<Void> signOut(HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        csrfTokenRepository.saveToken(null, request, response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public IdentityRepository.UserProfile me(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return identityService.getProfile(currentUser.userId());
    }

    @GetMapping("/contacts")
    public List<IdentityRepository.ContactView> contacts(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return identityService.listContacts(currentUser.userId());
    }

    @GetMapping("/recipients/{handle}")
    public IdentityRepository.ContactView recipient(
            @PathVariable String handle,
            HttpServletRequest request
    ) {
        rateLimiter.check("recipient", request.getRemoteAddr(), recipientMaxRequests);
        return identityService.findRecipient(handle);
    }

    private void establishSession(
            AuthenticatedUser user,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        if (request.getSession(false) != null) {
            request.changeSessionId();
        } else {
            request.getSession(true);
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        csrfTokenRepository.saveToken(null, request, response);
    }

    public record SignUpRequest(String handle, String displayName, String password) {
    }

    public record SignInRequest(String handle, String password) {
    }
}
