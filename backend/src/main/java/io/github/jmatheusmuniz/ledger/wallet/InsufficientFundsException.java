package io.github.jmatheusmuniz.ledger.wallet;

public class InsufficientFundsException extends RuntimeException {

    public InsufficientFundsException(long accountId, long balanceCents, long requiredCents) {
        super("Insufficient funds on account %d: balance=%d, required=%d"
                .formatted(accountId, balanceCents, requiredCents));
    }
}
