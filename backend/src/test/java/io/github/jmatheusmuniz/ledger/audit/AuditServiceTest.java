package io.github.jmatheusmuniz.ledger.audit;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditServiceTest {

    private static final Instant START = Instant.parse("2026-12-28T23:00:00Z");

    private final AuditRepository repository = mock(AuditRepository.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final MutableClock clock = new MutableClock(START);

    AuditServiceTest() {
        when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    }

    @Test
    void runsReconciliationOnceWhenNoSnapshotExists() {
        AuditSummaryView created = AuditSummaryView.from(1L, START, 4, 3, 0, 0, 0);
        when(repository.findLatest()).thenReturn(Optional.empty());
        when(repository.insertReconciliation()).thenReturn(created);

        AuditService service = new AuditService(repository, txManager, clock, Duration.ofSeconds(60));
        AuditSummaryView result = service.getSummary();

        assertEquals(created, result);
        verify(repository, times(1)).insertReconciliation();
    }

    @Test
    void reusesFreshSnapshotWithinMinInterval() {
        AuditSummaryView cached = AuditSummaryView.from(1L, START, 4, 3, 0, 0, 0);
        when(repository.findLatest()).thenReturn(Optional.of(cached));
        clock.advance(Duration.ofSeconds(59));

        AuditService service = new AuditService(repository, txManager, clock, Duration.ofSeconds(60));
        AuditSummaryView result = service.getSummary();

        assertEquals(cached, result);
        verify(repository, never()).insertReconciliation();
    }

    @Test
    void rerunsReconciliationWhenSnapshotIsStale() {
        AuditSummaryView stale = AuditSummaryView.from(1L, START, 4, 3, 0, 0, 0);
        AuditSummaryView fresh = AuditSummaryView.from(2L, START.plusSeconds(60), 5, 4, 0, 0, 0);
        when(repository.findLatest()).thenReturn(Optional.of(stale));
        when(repository.insertReconciliation()).thenReturn(fresh);
        clock.advance(Duration.ofSeconds(60));

        AuditService service = new AuditService(repository, txManager, clock, Duration.ofSeconds(60));
        AuditSummaryView result = service.getSummary();

        assertEquals(fresh, result);
        verify(repository, times(1)).insertReconciliation();
    }

    @Test
    void rejectsNegativeMinInterval() {
        assertThrows(IllegalArgumentException.class,
                () -> new AuditService(repository, txManager, clock, Duration.ofSeconds(-1)));
    }

    @Test
    void marksSummaryUnhealthyWhenAnyInvariantFails() {
        assertTrue(AuditSummaryView.from(1L, START, 4, 3, 0, 0, 0).healthy());
        assertFalse(AuditSummaryView.from(2L, START, 4, 3, 1, 0, 0).healthy());
        assertFalse(AuditSummaryView.from(3L, START, 4, 3, 0, 1, 0).healthy());
        assertFalse(AuditSummaryView.from(4L, START, 4, 3, 0, 0, 100).healthy());
    }

    private static final class MutableClock extends Clock {

        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
