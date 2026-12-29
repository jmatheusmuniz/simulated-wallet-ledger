package io.github.jmatheusmuniz.ledger.identity;

public class RecipientNotFoundException extends RuntimeException {

    public RecipientNotFoundException(String handle) {
        super("Recipient not found: " + handle);
    }
}
