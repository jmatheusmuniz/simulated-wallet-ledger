package io.github.jmatheusmuniz.ledger.wallet;

import java.util.UUID;

public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException(UUID idempotencyKey) {
        super("Idempotency key reused with a different request payload: " + idempotencyKey);
    }
}
