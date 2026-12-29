package io.github.jmatheusmuniz.ledger.security;

public class RateLimitExceededException extends RuntimeException {

    public RateLimitExceededException(String bucket) {
        super("Too many requests for " + bucket);
    }
}
