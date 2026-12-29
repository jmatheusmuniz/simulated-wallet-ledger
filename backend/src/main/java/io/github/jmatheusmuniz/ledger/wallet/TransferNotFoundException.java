package io.github.jmatheusmuniz.ledger.wallet;

import java.util.UUID;

public class TransferNotFoundException extends RuntimeException {

    public TransferNotFoundException(UUID transactionId) {
        super("Transfer not found: " + transactionId);
    }
}
