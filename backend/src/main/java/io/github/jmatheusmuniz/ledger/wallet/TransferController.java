package io.github.jmatheusmuniz.ledger.wallet;

import io.github.jmatheusmuniz.ledger.identity.AuthenticatedUser;
import io.github.jmatheusmuniz.ledger.identity.IdentityService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/transfers")
public class TransferController {

    private final TransferService transferService;
    private final IdentityService identityService;

    public TransferController(TransferService transferService, IdentityService identityService) {
        this.transferService = transferService;
        this.identityService = identityService;
    }

    @PostMapping
    public ResponseEntity<TransferResponse> createTransfer(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(value = "Idempotency-Key", required = false) String rawIdempotencyKey,
            @RequestBody CreateTransferRequest body
    ) {
        UUID idempotencyKey = parseIdempotencyKey(rawIdempotencyKey);
        if (body == null || body.toHandle() == null || body.toHandle().isBlank()) {
            throw new InvalidTransferException("Recipient handle is required");
        }
        if (body.amountCents() == null || body.amountCents() <= 0) {
            throw new InvalidTransferException("Transfer amount must be positive");
        }

        long toAccountId = identityService.resolveRecipientAccountId(body.toHandle());
        TransferExecution execution = transferService.transfer(
                currentUser.userId(),
                idempotencyKey,
                currentUser.accountId(),
                toAccountId,
                Money.ofCents(body.amountCents()),
                body.description()
        );
        TransferResult receipt = execution.receipt();
        TransferResponse response = new TransferResponse(
                receipt.transactionId(),
                currentUser.handle(),
                body.toHandle().trim().toLowerCase(Locale.ROOT),
                receipt.amount().cents(),
                receipt.description(),
                receipt.fromBalanceAfterCents(),
                receipt.createdAt()
        );

        if (execution.replayed()) {
            return ResponseEntity.ok()
                    .header("Idempotent-Replayed", "true")
                    .body(response);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/api/transfers/" + receipt.transactionId()))
                .body(response);
    }

    @GetMapping("/{id}")
    public TransferReceiptView getReceipt(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable UUID id
    ) {
        return transferService.getReceiptForParticipant(id, currentUser.accountId());
    }

    private UUID parseIdempotencyKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new InvalidTransferException("Idempotency-Key header is required");
        }
        try {
            return UUID.fromString(rawKey.trim());
        } catch (IllegalArgumentException ex) {
            throw new InvalidTransferException("Idempotency-Key header must be a valid UUID");
        }
    }

    public record CreateTransferRequest(String toHandle, Long amountCents, String description) {
    }

    public record TransferResponse(
            UUID transactionId,
            String fromHandle,
            String toHandle,
            long amountCents,
            String description,
            long balanceAfterCents,
            Instant createdAt
    ) {
    }
}
