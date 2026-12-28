package io.github.jmatheusmuniz.ledger.wallet;

import java.time.Instant;
import java.util.UUID;

public record TransferResult(
        UUID transactionId,
        String kind,
        long fromAccountId,
        long toAccountId,
        Money amount,
        String description,
        long fromBalanceAfterCents,
        long toBalanceAfterCents,
        Instant createdAt
) {
}
