package io.github.jmatheusmuniz.ledger.statement;

import java.time.Instant;
import java.util.UUID;

public record StatementEntryView(
        long entryId,
        UUID transactionId,
        String kind,
        String counterpartyHandle,
        String counterpartyDisplayName,
        long amountCents,
        long balanceAfterCents,
        String description,
        Instant createdAt
) {
}
