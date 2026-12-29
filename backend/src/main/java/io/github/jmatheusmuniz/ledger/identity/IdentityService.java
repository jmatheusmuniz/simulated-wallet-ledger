package io.github.jmatheusmuniz.ledger.identity;

import io.github.jmatheusmuniz.ledger.wallet.Money;
import io.github.jmatheusmuniz.ledger.wallet.TransferService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class IdentityService {

    static final Money INITIAL_CREDIT = Money.ofCents(100_000L);
    static final Pattern HANDLE_PATTERN = Pattern.compile("^[a-z0-9_]{3,30}$");
    static final int MIN_PASSWORD_LENGTH = 12;
    static final int MAX_PASSWORD_BYTES = 72;
    static final int MAX_DISPLAY_NAME_LENGTH = 60;

    private final IdentityRepository repository;
    private final TransferService transferService;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final String dummyPasswordHash;

    public IdentityService(
            IdentityRepository repository,
            TransferService transferService,
            PasswordEncoder passwordEncoder,
            TransactionTemplate transactionTemplate
    ) {
        this.repository = repository;
        this.transferService = transferService;
        this.passwordEncoder = passwordEncoder;
        this.transactionTemplate = transactionTemplate;
        this.dummyPasswordHash = passwordEncoder.encode("dummy-timing-guard-password");
    }

    @Transactional
    public AuthenticatedUser createDemoUser() {
        String handle = "demo_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return createFundedCustomer(handle, "Visitante", null);
    }

    public AuthenticatedUser signUp(String rawHandle, String rawDisplayName, String rawPassword) {
        String handle = normalizeHandle(rawHandle);
        if (!HANDLE_PATTERN.matcher(handle).matches()) {
            throw new InvalidRegistrationException(
                    "Handle must be 3-30 lowercase letters, digits, or underscores");
        }
        if (handle.startsWith("demo_") || "issuer".equals(handle)) {
            throw new InvalidRegistrationException("Handle prefix 'demo_' and handle 'issuer' are reserved");
        }
        String displayName = normalizeDisplayName(rawDisplayName, handle);
        if (rawPassword == null
                || rawPassword.length() < MIN_PASSWORD_LENGTH
                || rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new InvalidRegistrationException(
                    "Password must be at least " + MIN_PASSWORD_LENGTH + " characters and at most "
                            + MAX_PASSWORD_BYTES + " UTF-8 bytes");
        }

        String passwordHash = passwordEncoder.encode(rawPassword);
        try {
            return transactionTemplate.execute(status ->
                    createFundedCustomer(handle, displayName, passwordHash));
        } catch (DuplicateKeyException ex) {
            throw new DuplicateHandleException(handle);
        }
    }

    public AuthenticatedUser authenticate(String rawHandle, String rawPassword) {
        String handle = normalizeHandle(rawHandle);
        if (handle.isEmpty() || rawPassword == null || rawPassword.isEmpty()) {
            throw new InvalidCredentialsException();
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            passwordEncoder.matches("invalid-password-over-limit", dummyPasswordHash);
            throw new InvalidCredentialsException();
        }

        IdentityRepository.UserAccountRecord user = repository.findByHandle(handle).orElse(null);
        if (user == null || user.passwordHash() == null) {
            passwordEncoder.matches(rawPassword, dummyPasswordHash);
            throw new InvalidCredentialsException();
        }
        if (!passwordEncoder.matches(rawPassword, user.passwordHash())) {
            throw new InvalidCredentialsException();
        }
        return new AuthenticatedUser(user.userId(), user.accountId(), user.handle());
    }

    public IdentityRepository.UserProfile getProfile(UUID userId) {
        return repository.findProfileByUserId(userId)
                .orElseThrow(InvalidCredentialsException::new);
    }

    public List<IdentityRepository.ContactView> listContacts(UUID excludeUserId) {
        return repository.findBuiltInContacts(excludeUserId);
    }

    public IdentityRepository.ContactView findRecipient(String rawHandle) {
        String handle = normalizeHandle(rawHandle);
        return repository.findRecipientByHandle(handle)
                .orElseThrow(() -> new RecipientNotFoundException(handle));
    }

    public long resolveRecipientAccountId(String rawHandle) {
        String handle = normalizeHandle(rawHandle);
        return repository.findCustomerAccountIdByHandle(handle)
                .orElseThrow(() -> new RecipientNotFoundException(handle));
    }

    private AuthenticatedUser createFundedCustomer(String handle, String displayName, String passwordHash) {
        UUID userId = repository.insertUser(handle, displayName, passwordHash);
        long accountId = repository.insertCustomerAccount(userId);
        long issuerAccountId = repository.findIssuerAccountId();
        transferService.issueInitialCredit(
                issuerAccountId, accountId, INITIAL_CREDIT, "Initial fictitious credit");
        return new AuthenticatedUser(userId, accountId, handle);
    }

    private String normalizeHandle(String rawHandle) {
        if (rawHandle == null) {
            return "";
        }
        return rawHandle.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeDisplayName(String rawDisplayName, String fallback) {
        if (rawDisplayName == null) {
            return fallback;
        }
        String trimmed = rawDisplayName.trim();
        if (trimmed.isEmpty()) {
            return fallback;
        }
        if (trimmed.length() > MAX_DISPLAY_NAME_LENGTH) {
            throw new InvalidRegistrationException(
                    "Display name must not exceed " + MAX_DISPLAY_NAME_LENGTH + " characters");
        }
        return trimmed;
    }
}
