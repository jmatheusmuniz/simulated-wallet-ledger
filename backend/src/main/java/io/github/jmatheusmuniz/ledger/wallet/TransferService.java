package io.github.jmatheusmuniz.ledger.wallet;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Service
public class TransferService {

    static final String KIND_CUSTOMER = "CUSTOMER";
    static final String KIND_ISSUER = "ISSUER";
    static final String TX_TRANSFER = "TRANSFER";
    static final String TX_INITIAL_CREDIT = "INITIAL_CREDIT";
    static final int MAX_DESCRIPTION_LENGTH = 140;

    private final WalletRepository repository;

    public TransferService(WalletRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public TransferExecution transfer(
            UUID userId,
            UUID idempotencyKey,
            long fromAccountId,
            long toAccountId,
            Money amount,
            String description
    ) {
        if (userId == null) {
            throw new InvalidTransferException("User id is required");
        }
        if (idempotencyKey == null) {
            throw new InvalidTransferException("Idempotency key is required");
        }
        String normalizedDescription = validateMoveInputs(fromAccountId, toAccountId, amount, description);
        String requestHash = RequestHash.sha256Hex(
                fromAccountId, toAccountId, amount.cents(), normalizedDescription);

        boolean inserted = repository.insertIdempotencyKey(userId, idempotencyKey, requestHash);
        if (!inserted) {
            WalletRepository.IdempotencyRecord existing = repository.findIdempotencyKey(userId, idempotencyKey)
                    .orElseThrow(() -> new IllegalStateException(
                            "Idempotency key disappeared during lookup: " + idempotencyKey));
            if (!existing.requestHash().equals(requestHash)) {
                throw new IdempotencyConflictException(idempotencyKey);
            }
            if (existing.transactionId() == null) {
                throw new IllegalStateException(
                        "Idempotency key has no linked transaction: " + idempotencyKey);
            }
            TransferResult receipt = repository.findTransferReceipt(existing.transactionId())
                    .orElseThrow(() -> new IllegalStateException(
                            "Transaction receipt missing for idempotency key: " + idempotencyKey));
            return new TransferExecution(receipt, true);
        }

        TransferResult receipt = executeMove(
                fromAccountId, toAccountId, amount, normalizedDescription, TX_TRANSFER, userId);
        repository.linkIdempotencyKey(userId, idempotencyKey, receipt.transactionId());
        return new TransferExecution(receipt, false);
    }

    @Transactional
    public TransferResult transfer(long fromAccountId, long toAccountId, Money amount, String description) {
        String normalizedDescription = validateMoveInputs(fromAccountId, toAccountId, amount, description);
        return executeMove(fromAccountId, toAccountId, amount, normalizedDescription, TX_TRANSFER, null);
    }

    @Transactional
    public TransferResult issueInitialCredit(
            long issuerAccountId,
            long customerAccountId,
            Money amount,
            String description
    ) {
        String normalizedDescription = validateMoveInputs(issuerAccountId, customerAccountId, amount, description);
        return executeMove(issuerAccountId, customerAccountId, amount, normalizedDescription, TX_INITIAL_CREDIT, null);
    }

    private String validateMoveInputs(long fromAccountId, long toAccountId, Money amount, String description) {
        if (amount == null || !amount.isPositive()) {
            throw new InvalidTransferException("Transfer amount must be positive");
        }
        if (fromAccountId == toAccountId) {
            throw new InvalidTransferException("Source and destination accounts must differ");
        }
        return normalizeDescription(description);
    }

    private TransferResult executeMove(
            long fromAccountId,
            long toAccountId,
            Money amount,
            String normalizedDescription,
            String txKind,
            UUID expectedOwnerUserId
    ) {
        Map<Long, WalletRepository.LockedAccount> locked =
                repository.lockAccountsInOrder(fromAccountId, toAccountId);
        WalletRepository.LockedAccount from = locked.get(fromAccountId);
        if (from == null) {
            throw new AccountNotFoundException(fromAccountId);
        }
        WalletRepository.LockedAccount to = locked.get(toAccountId);
        if (to == null) {
            throw new AccountNotFoundException(toAccountId);
        }

        if (TX_TRANSFER.equals(txKind)) {
            if (!KIND_CUSTOMER.equals(from.kind()) || !KIND_CUSTOMER.equals(to.kind())) {
                throw new InvalidTransferException("Transfers are only allowed between customer accounts");
            }
            if (expectedOwnerUserId != null && !expectedOwnerUserId.equals(from.userId())) {
                throw new InvalidTransferException("Source account does not belong to user");
            }
            if (from.balanceCents() < amount.cents()) {
                throw new InsufficientFundsException(fromAccountId, from.balanceCents(), amount.cents());
            }
        } else {
            if (!KIND_ISSUER.equals(from.kind()) || !KIND_CUSTOMER.equals(to.kind())) {
                throw new InvalidTransferException("Initial credit must move from ISSUER to CUSTOMER");
            }
        }

        long amountCents = amount.cents();
        long fromBalanceAfter = repository.adjustBalance(fromAccountId, -amountCents);
        long toBalanceAfter = repository.adjustBalance(toAccountId, amountCents);

        WalletRepository.InsertedTransaction tx = repository.insertTransaction(
                txKind, fromAccountId, toAccountId, amountCents, normalizedDescription);
        repository.insertEntry(tx.id(), fromAccountId, -amountCents, fromBalanceAfter);
        repository.insertEntry(tx.id(), toAccountId, amountCents, toBalanceAfter);

        return new TransferResult(
                tx.id(),
                txKind,
                fromAccountId,
                toAccountId,
                amount,
                normalizedDescription,
                fromBalanceAfter,
                toBalanceAfter,
                tx.createdAt()
        );
    }

    private String normalizeDescription(String description) {
        if (description == null) {
            return null;
        }
        String trimmed = description.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_DESCRIPTION_LENGTH) {
            throw new InvalidTransferException(
                    "Description must not exceed " + MAX_DESCRIPTION_LENGTH + " characters");
        }
        return trimmed;
    }
}
