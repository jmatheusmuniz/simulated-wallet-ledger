package io.github.jmatheusmuniz.ledger.wallet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    @Mock
    private WalletRepository repository;

    private TransferService service;

    @BeforeEach
    void setUp() {
        service = new TransferService(repository);
    }

    @Test
    void rejectsInvalidInputsBeforeCallingRepository() {
        assertThrows(InvalidTransferException.class,
                () -> service.transfer(1L, 2L, null, "test"));
        assertThrows(InvalidTransferException.class,
                () -> service.transfer(1L, 2L, Money.ZERO, "test"));
        assertThrows(InvalidTransferException.class,
                () -> service.transfer(1L, 1L, Money.ofCents(100), "self"));
        assertThrows(InvalidTransferException.class,
                () -> service.transfer(1L, 2L, Money.ofCents(100), "a".repeat(141)));

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingSourceOrDestinationAccount() {
        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                2L, new WalletRepository.LockedAccount(2L, "CUSTOMER", 5000L)
        ));
        assertThrows(AccountNotFoundException.class,
                () -> service.transfer(1L, 2L, Money.ofCents(100), null));

        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, "CUSTOMER", 5000L)
        ));
        assertThrows(AccountNotFoundException.class,
                () -> service.transfer(1L, 2L, Money.ofCents(100), null));
    }

    @Test
    void rejectsIssuerAccountInCustomerTransfer() {
        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, "ISSUER", 0L),
                2L, new WalletRepository.LockedAccount(2L, "CUSTOMER", 5000L)
        ));

        assertThrows(InvalidTransferException.class,
                () -> service.transfer(1L, 2L, Money.ofCents(100), "blocked"));
        verify(repository, never()).adjustBalance(anyLong(), anyLong());
    }

    @Test
    void rejectsInsufficientFundsWithoutUpdatingBalances() {
        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, "CUSTOMER", 500L),
                2L, new WalletRepository.LockedAccount(2L, "CUSTOMER", 1000L)
        ));

        assertThrows(InsufficientFundsException.class,
                () -> service.transfer(1L, 2L, Money.ofCents(501), "too much"));
        verify(repository, never()).adjustBalance(anyLong(), anyLong());
        verify(repository, never()).insertTransaction(anyString(), anyLong(), anyLong(), anyLong(), anyString());
    }

    @Test
    void executesCustomerTransferAndNormalizesDescription() {
        UUID txId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-28T23:00:00Z");

        when(repository.lockAccountsInOrder(2L, 1L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, "CUSTOMER", 2000L),
                2L, new WalletRepository.LockedAccount(2L, "CUSTOMER", 10000L)
        ));
        when(repository.adjustBalance(2L, -3000L)).thenReturn(7000L);
        when(repository.adjustBalance(1L, 3000L)).thenReturn(5000L);
        when(repository.insertTransaction("TRANSFER", 2L, 1L, 3000L, "lunch"))
                .thenReturn(new WalletRepository.InsertedTransaction(txId, createdAt));

        TransferResult result = service.transfer(2L, 1L, Money.ofCents(3000), "  lunch  ");

        assertEquals(txId, result.transactionId());
        assertEquals("TRANSFER", result.kind());
        assertEquals(7000L, result.fromBalanceAfterCents());
        assertEquals(5000L, result.toBalanceAfterCents());
        assertEquals("lunch", result.description());
        assertEquals(createdAt, result.createdAt());

        InOrder order = inOrder(repository);
        order.verify(repository).lockAccountsInOrder(2L, 1L);
        order.verify(repository).adjustBalance(2L, -3000L);
        order.verify(repository).adjustBalance(1L, 3000L);
        order.verify(repository).insertTransaction("TRANSFER", 2L, 1L, 3000L, "lunch");
        order.verify(repository).insertEntry(txId, 2L, -3000L, 7000L);
        order.verify(repository).insertEntry(txId, 1L, 3000L, 5000L);
    }

    @Test
    void convertsBlankDescriptionToNullAndAllowsNegativeIssuerBalance() {
        UUID txId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-28T23:00:00Z");

        when(repository.lockAccountsInOrder(1L, 2L)).thenReturn(Map.of(
                1L, new WalletRepository.LockedAccount(1L, "ISSUER", 0L),
                2L, new WalletRepository.LockedAccount(2L, "CUSTOMER", 0L)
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
}
