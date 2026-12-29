package io.github.jmatheusmuniz.ledger.statement;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StatementServiceTest {

    private final StatementRepository repository = mock(StatementRepository.class);
    private final StatementService service = new StatementService(repository);

    @Test
    void usesDefaultLimitOfTwentyWhenOmitted() {
        when(repository.findEntries(7L, null, 21)).thenReturn(List.of());

        StatementPage page = service.getStatement(7L, null, null);

        assertTrue(page.items().isEmpty());
        assertNull(page.nextBefore());
        assertFalse(page.hasMore());
        verify(repository).findEntries(7L, null, 21);
    }

    @Test
    void trimsExtraRowAndSetsNextBeforeWhenMoreEntriesExist() {
        StatementEntryView e3 = entry(30L);
        StatementEntryView e2 = entry(20L);
        StatementEntryView e1 = entry(10L);
        when(repository.findEntries(7L, 40L, 3)).thenReturn(List.of(e3, e2, e1));

        StatementPage page = service.getStatement(7L, 40L, 2);

        assertEquals(List.of(e3, e2), page.items());
        assertTrue(page.hasMore());
        assertEquals(20L, page.nextBefore());
    }

    @Test
    void returnsHasMoreFalseAtExactLimitBoundary() {
        StatementEntryView e2 = entry(20L);
        StatementEntryView e1 = entry(10L);
        when(repository.findEntries(7L, null, 3)).thenReturn(List.of(e2, e1));

        StatementPage page = service.getStatement(7L, null, 2);

        assertEquals(List.of(e2, e1), page.items());
        assertFalse(page.hasMore());
        assertNull(page.nextBefore());
    }

    @Test
    void rejectsOutOfRangeLimitsAndNonPositiveCursors() {
        assertThrows(IllegalArgumentException.class, () -> service.getStatement(7L, null, 0));
        assertThrows(IllegalArgumentException.class, () -> service.getStatement(7L, null, 101));
        assertThrows(IllegalArgumentException.class, () -> service.getStatement(7L, 0L, 20));
        assertThrows(IllegalArgumentException.class, () -> service.getStatement(7L, -5L, 20));
        verifyNoInteractions(repository);
    }

    private StatementEntryView entry(long entryId) {
        return new StatementEntryView(
                entryId,
                UUID.randomUUID(),
                "TRANSFER",
                "ana",
                "Ana",
                -500L,
                99_500L,
                "coffee",
                Instant.parse("2026-12-28T23:00:00Z")
        );
    }
}
