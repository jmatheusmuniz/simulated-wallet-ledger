package io.github.jmatheusmuniz.ledger.audit;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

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
    void runsReconciliationOnceWithRepeatableReadWhenNoSnapshotExists() {
        AuditSummaryView created = AuditSummaryView.from(1L, START, 4, 3, 0, 0, 0);
        when(repository.findLatest()).thenReturn(Optional.empty());
        when(repository.insertReconciliation(START)).thenReturn(created);

        AuditService service = new AuditService(repository, txManager, clock, Duration.ofSeconds(60));
        AuditSummaryView result = service.getSummary();

        assertEquals(created, result);
        verify(repository, times(1)).insertReconciliation(START);
        ArgumentCaptor<TransactionDefinition> defCaptor = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(txManager).getTransaction(defCaptor.capture());
        assertEquals(TransactionDefinition.ISOLATION_REPEATABLE_READ, defCaptor.getValue().getIsolationLevel());
    }

    @Test
    void reusesFreshSnapshotWithinMinInterval() {
        AuditSummaryView cached = AuditSummaryView.from(1L, START, 4, 3, 0, 0, 0);
        when(repository.findLatest()).thenReturn(Optional.of(cached));
        clock.advance(Duration.ofSeconds(59));

        AuditService service = new AuditService(repository, txManager, clock, Duration.ofSeconds(60));
        AuditSummaryView result = service.getSummary();

        assertEquals(cached, result);
        verify(repository, never()).insertReconciliation(any());
    }

    @Test
    void rerunsReconciliationWhenSnapshotIsStale() {
        AuditSummaryView stale = AuditSummaryView.from(1L, START, 4, 3, 0, 0, 0);
        Instant rerunAt = START.plusSeconds(60);
        AuditSummaryView fresh = AuditSummaryView.from(2L, rerunAt, 5, 4, 0, 0, 0);
        when(repository.findLatest()).thenReturn(Optional.of(stale));
        when(repository.insertReconciliation(rerunAt)).thenReturn(fresh);
        clock.advance(Duration.ofSeconds(60));

        AuditService service = new AuditService(repository, txManager, clock, Duration.ofSeconds(60));
        AuditSummaryView result = service.getSummary();

        assertEquals(fresh, result);
        verify(repository, times(1)).insertReconciliation(rerunAt);
    }

    @Test
    void returnsStaleSnapshotImmediatelyWhileAnotherScanIsRunning() throws Exception {
        AuditSummaryView stale = AuditSummaryView.from(1L, START, 4, 3, 0, 0, 0);
        Instant rerunAt = START.plusSeconds(60);
        AuditSummaryView fresh = AuditSummaryView.from(2L, rerunAt, 5, 4, 0, 0, 0);
        CountDownLatch scanStarted = new CountDownLatch(1);
        CountDownLatch releaseScan = new CountDownLatch(1);

        when(repository.findLatest()).thenReturn(Optional.of(stale));
        when(repository.insertReconciliation(rerunAt)).thenAnswer(inv -> {
            scanStarted.countDown();
            assertTrue(releaseScan.await(5, TimeUnit.SECONDS));
            return fresh;
        });
        clock.advance(Duration.ofSeconds(60));

        AuditService service = new AuditService(repository, txManager, clock, Duration.ofSeconds(60));
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<AuditSummaryView> first = pool.submit(service::getSummary);
            assertTrue(scanStarted.await(5, TimeUnit.SECONDS));

            AuditSummaryView second = pool.submit(service::getSummary).get(5, TimeUnit.SECONDS);
            assertEquals(stale, second);

            releaseScan.countDown();
            assertEquals(fresh, first.get(5, TimeUnit.SECONDS));
        }

        verify(repository, times(1)).insertReconciliation(rerunAt);
    }

    @Test
    void coldStartWaitsAndReusesFirstConcurrentScan() throws Exception {
        AuditSummaryView created = AuditSummaryView.from(1L, START, 4, 3, 0, 0, 0);
        AtomicReference<AuditSummaryView> stored = new AtomicReference<>();
        CountDownLatch scanStarted = new CountDownLatch(1);
        CountDownLatch releaseScan = new CountDownLatch(1);

        when(repository.findLatest()).thenAnswer(inv -> Optional.ofNullable(stored.get()));
        when(repository.insertReconciliation(START)).thenAnswer(inv -> {
            scanStarted.countDown();
            assertTrue(releaseScan.await(5, TimeUnit.SECONDS));
            stored.set(created);
            return created;
        });

        AuditService service = new AuditService(repository, txManager, clock, Duration.ofSeconds(60));
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<AuditSummaryView> first = pool.submit(service::getSummary);
            assertTrue(scanStarted.await(5, TimeUnit.SECONDS));

            Future<AuditSummaryView> second = pool.submit(service::getSummary);
            Thread.sleep(100);
            assertFalse(second.isDone());

            releaseScan.countDown();
            assertEquals(created, first.get(5, TimeUnit.SECONDS));
            assertEquals(created, second.get(5, TimeUnit.SECONDS));
        }

        verify(repository, times(1)).insertReconciliation(START);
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
