package io.github.jmatheusmuniz.ledger.wallet;

import java.time.Instant;
import java.util.UUID;

public record TransferReceiptView(
        UUID transactionId,
        String fromHandle,
        String fromDisplayName,
        String toHandle,
        String toDisplayName,
        long amountCents,
        String description,
        long balanceAfterCents,
        Instant createdAt
) {
}
