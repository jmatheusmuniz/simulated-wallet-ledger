package io.github.jmatheusmuniz.ledger.wallet;

public class AccountNotFoundException extends RuntimeException {

    public AccountNotFoundException(long accountId) {
        super("Account not found: " + accountId);
    }
}
