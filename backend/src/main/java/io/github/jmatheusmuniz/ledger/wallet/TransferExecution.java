package io.github.jmatheusmuniz.ledger.wallet;

public record TransferExecution(TransferResult receipt, boolean replayed) {
}
