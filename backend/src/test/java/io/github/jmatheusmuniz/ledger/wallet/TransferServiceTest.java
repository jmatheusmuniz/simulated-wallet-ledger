package io.github.jmatheusmuniz.ledger.wallet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    private static final UUID ANA_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID BRUNO_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Mock
    private WalletRepository repository;

    private TransferService service;

    @BeforeEach
    void setUp() {
        service = new TransferService(repository);
    }

    @Test
    void rejectsInvalidInputsBeforeCallingRepository() {
        UUID key = UUID.randomUUID();
        assertThrows(InvalidTransferException.class,
                () -> service.transfer(ANA_ID, key, 1L, 2L, null, "test"));
        assertThrows(InvalidTransferException.class,
                () -> service.transfer(ANA_ID, key, 1L, 2L, Money.ZERO, "test"));
        assertThrows(InvalidTransferException.class,
                () -> service.transfer(ANA_ID, key, 1L, 1L, Money.ofCents(100), "self"));
        assertThrows(InvalidTransferException.class,
                () -> service.transfer(ANA_ID, key, 1L, 2L, Money.ofCents(100), "a".repeat(141)));
        assertThrows(InvalidTransferException.class,
                () -> service.transfer(null, key, 1L, 2L, Money.ofCents(100), "test"));
        assertThrows(InvalidTransferException.class,
                () -> service.transfer(ANA_ID, null, 1L, 2L, Money.ofCents(100), "test"));

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingSourceOrDestinationAccount() {
        UUID key = UUID.randomUUID();
        String hash = RequestHash.sha256Hex(1L, 2L, 100L, null);
        when(repository.insertIdempotencyKey(ANA_ID, key, hash)).thenReturn(true);

        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                2L, new WalletRepository.LockedAccount(2L, BRUNO_ID, "CUSTOMER", 5000L)
        ));
        assertThrows(AccountNotFoundException.class,
                () -> service.transfer(ANA_ID, key, 1L, 2L, Money.ofCents(100), null));

        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, ANA_ID, "CUSTOMER", 5000L)
        ));
        assertThrows(AccountNotFoundException.class,
                () -> service.transfer(ANA_ID, key, 1L, 2L, Money.ofCents(100), null));
        verify(repository, never()).linkIdempotencyKey(any(), any(), any());
    }

    @Test
    void rejectsIssuerAccountInCustomerTransfer() {
        UUID key = UUID.randomUUID();
        String hash = RequestHash.sha256Hex(1L, 2L, 100L, "blocked");
        when(repository.insertIdempotencyKey(ANA_ID, key, hash)).thenReturn(true);
        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, null, "ISSUER", 0L),
                2L, new WalletRepository.LockedAccount(2L, BRUNO_ID, "CUSTOMER", 5000L)
        ));

        assertThrows(InvalidTransferException.class,
                () -> service.transfer(ANA_ID, key, 1L, 2L, Money.ofCents(100), "blocked"));
        verify(repository, never()).adjustBalance(anyLong(), anyLong());
        verify(repository, never()).linkIdempotencyKey(any(), any(), any());
    }

    @Test
    void rejectsInsufficientFundsWithoutUpdatingBalances() {
        UUID key = UUID.randomUUID();
        String hash = RequestHash.sha256Hex(1L, 2L, 501L, "too much");
        when(repository.insertIdempotencyKey(ANA_ID, key, hash)).thenReturn(true);
        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, ANA_ID, "CUSTOMER", 500L),
                2L, new WalletRepository.LockedAccount(2L, BRUNO_ID, "CUSTOMER", 1000L)
        ));

        assertThrows(InsufficientFundsException.class,
                () -> service.transfer(ANA_ID, key, 1L, 2L, Money.ofCents(501), "too much"));
        verify(repository, never()).adjustBalance(anyLong(), anyLong());
        verify(repository, never()).insertTransaction(anyString(), anyLong(), anyLong(), anyLong(), anyString());
        verify(repository, never()).linkIdempotencyKey(any(), any(), any());
    }

    @Test
    void executesCustomerTransferAndNormalizesDescription() {
        UUID key = UUID.randomUUID();
        UUID txId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-28T23:00:00Z");
        String hash = RequestHash.sha256Hex(2L, 1L, 3000L, "lunch");

        when(repository.insertIdempotencyKey(BRUNO_ID, key, hash)).thenReturn(true);
        when(repository.lockAccountsInOrder(2L, 1L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, ANA_ID, "CUSTOMER", 2000L),
                2L, new WalletRepository.LockedAccount(2L, BRUNO_ID, "CUSTOMER", 10000L)
        ));
        when(repository.adjustBalance(2L, -3000L)).thenReturn(7000L);
        when(repository.adjustBalance(1L, 3000L)).thenReturn(5000L);
        when(repository.insertTransaction("TRANSFER", 2L, 1L, 3000L, "lunch"))
                .thenReturn(new WalletRepository.InsertedTransaction(txId, createdAt));

        TransferExecution execution = service.transfer(
                BRUNO_ID, key, 2L, 1L, Money.ofCents(3000), "  lunch  ");
        TransferResult result = execution.receipt();

        assertFalse(execution.replayed());
        assertEquals(txId, result.transactionId());
        assertEquals("TRANSFER", result.kind());
        assertEquals(7000L, result.fromBalanceAfterCents());
        assertEquals(5000L, result.toBalanceAfterCents());
        assertEquals("lunch", result.description());
        assertEquals(createdAt, result.createdAt());

        InOrder order = inOrder(repository);
        order.verify(repository).insertIdempotencyKey(BRUNO_ID, key, hash);
        order.verify(repository).lockAccountsInOrder(2L, 1L);
        order.verify(repository).adjustBalance(2L, -3000L);
        order.verify(repository).adjustBalance(1L, 3000L);
        order.verify(repository).insertTransaction("TRANSFER", 2L, 1L, 3000L, "lunch");
        order.verify(repository).insertEntry(txId, 2L, -3000L, 7000L);
        order.verify(repository).insertEntry(txId, 1L, 3000L, 5000L);
        order.verify(repository).linkIdempotencyKey(BRUNO_ID, key, txId);
    }

    @Test
    void convertsBlankDescriptionToNullAndAllowsNegativeIssuerBalance() {
        UUID txId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-28T23:00:00Z");

        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, null, "ISSUER", 0L),
                2L, new WalletRepository.LockedAccount(2L, BRUNO_ID, "CUSTOMER", 0L)
        ));
        when(repository.adjustBalance(1L, -100_000L)).thenReturn(-100_000L);
        when(repository.adjustBalance(2L, 100_000L)).thenReturn(100_000L);
        when(repository.insertTransaction("INITIAL_CREDIT", 1L, 2L, 100_000L, null))
                .thenReturn(new WalletRepository.InsertedTransaction(txId, createdAt));

        TransferResult result = service.issueInitialCredit(1L, 2L, Money.ofCents(100_000L), "   ");

        assertEquals("INITIAL_CREDIT", result.kind());
        assertEquals(-100_000L, result.fromBalanceAfterCents());
        assertEquals(100_000L, result.toBalanceAfterCents());
        assertNull(result.description());
    }

    @Test
    void executesIdempotentTransferAndLinksKey() {
        UUID key = UUID.randomUUID();
        UUID txId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-28T23:00:00Z");
        String hash = RequestHash.sha256Hex(1L, 2L, 5000L, "lunch");

        when(repository.insertIdempotencyKey(ANA_ID, key, hash)).thenReturn(true);
        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, ANA_ID, "CUSTOMER", 10_000L),
                2L, new WalletRepository.LockedAccount(2L, BRUNO_ID, "CUSTOMER", 2000L)
        ));
        when(repository.adjustBalance(1L, -5000L)).thenReturn(5000L);
        when(repository.adjustBalance(2L, 5000L)).thenReturn(7000L);
        when(repository.insertTransaction("TRANSFER", 1L, 2L, 5000L, "lunch"))
                .thenReturn(new WalletRepository.InsertedTransaction(txId, createdAt));

        TransferExecution execution = service.transfer(
                ANA_ID, key, 1L, 2L, Money.ofCents(5000L), "  lunch  ");

        assertFalse(execution.replayed());
        assertEquals(txId, execution.receipt().transactionId());

        InOrder order = inOrder(repository);
        order.verify(repository).insertIdempotencyKey(ANA_ID, key, hash);
        order.verify(repository).lockAccountsInOrder(1L, 2L);
        order.verify(repository).adjustBalance(1L, -5000L);
        order.verify(repository).adjustBalance(2L, 5000L);
        order.verify(repository).insertTransaction("TRANSFER", 1L, 2L, 5000L, "lunch");
        order.verify(repository).linkIdempotencyKey(ANA_ID, key, txId);
    }

    @Test
    void replaysReceiptWithoutLockingAccountsWhenKeyAlreadyExistsWithSameHash() {
        UUID key = UUID.randomUUID();
        UUID txId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-28T23:00:00Z");
        String hash = RequestHash.sha256Hex(1L, 2L, 5000L, "lunch");
        TransferResult stored = new TransferResult(
                txId, "TRANSFER", 1L, 2L, Money.ofCents(5000L), "lunch", 5000L, 7000L, createdAt);

        when(repository.insertIdempotencyKey(ANA_ID, key, hash)).thenReturn(false);
        when(repository.findIdempotencyKey(ANA_ID, key))
                .thenReturn(Optional.of(new WalletRepository.IdempotencyRecord(hash, txId)));
        when(repository.findTransferReceipt(txId)).thenReturn(Optional.of(stored));

        TransferExecution execution = service.transfer(
                ANA_ID, key, 1L, 2L, Money.ofCents(5000L), "lunch");

        assertTrue(execution.replayed());
        assertEquals(stored, execution.receipt());
        verify(repository, never()).lockAccountsInOrder(anyLong(), anyLong());
        verify(repository, never()).adjustBalance(anyLong(), anyLong());
    }

    @Test
    void rejectsReusedKeyWithDifferentPayloadHash() {
        UUID key = UUID.randomUUID();
        String hash = RequestHash.sha256Hex(1L, 2L, 6000L, "lunch");
        String differentHash = RequestHash.sha256Hex(1L, 2L, 5000L, "lunch");

        when(repository.insertIdempotencyKey(ANA_ID, key, hash)).thenReturn(false);
        when(repository.findIdempotencyKey(ANA_ID, key))
                .thenReturn(Optional.of(new WalletRepository.IdempotencyRecord(differentHash, UUID.randomUUID())));

        assertThrows(IdempotencyConflictException.class,
                () -> service.transfer(ANA_ID, key, 1L, 2L, Money.ofCents(6000L), "lunch"));
        verify(repository, never()).lockAccountsInOrder(anyLong(), anyLong());
        verify(repository, never()).adjustBalance(anyLong(), anyLong());
    }

    @Test
    void rejectsTransferFromAnotherUsersAccount() {
        UUID key = UUID.randomUUID();
        String hash = RequestHash.sha256Hex(2L, 1L, 1000L, null);

        when(repository.insertIdempotencyKey(ANA_ID, key, hash)).thenReturn(true);
        when(repository.lockAccountsInOrder(2L, 1L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, ANA_ID, "CUSTOMER", 10_000L),
                2L, new WalletRepository.LockedAccount(2L, BRUNO_ID, "CUSTOMER", 10_000L)
        ));

        assertThrows(InvalidTransferException.class,
                () -> service.transfer(ANA_ID, key, 2L, 1L, Money.ofCents(1000L), null));
        verify(repository, never()).adjustBalance(anyLong(), anyLong());
        verify(repository, never()).linkIdempotencyKey(any(), any(), any());
    }
}
