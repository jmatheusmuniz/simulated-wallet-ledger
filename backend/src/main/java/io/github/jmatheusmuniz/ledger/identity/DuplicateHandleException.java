package io.github.jmatheusmuniz.ledger.identity;

public class DuplicateHandleException extends RuntimeException {

    public DuplicateHandleException(String handle) {
        super("Handle already registered: " + handle);
    }
}
