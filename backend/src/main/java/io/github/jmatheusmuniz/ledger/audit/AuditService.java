package io.github.jmatheusmuniz.ledger.audit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class AuditService {

    private final AuditRepository repository;
    private final TransactionTemplate repeatableReadTx;
    private final Clock clock;
    private final Duration minInterval;
    private final ReentrantLock reconciliationLock = new ReentrantLock();

    @Autowired
    public AuditService(
            AuditRepository repository,
            PlatformTransactionManager transactionManager,
            @Value("${app.audit.reconciliation-min-interval-seconds:60}") long minIntervalSeconds
    ) {
        this(repository, transactionManager, Clock.systemUTC(), Duration.ofSeconds(minIntervalSeconds));
    }

    AuditService(
            AuditRepository repository,
            PlatformTransactionManager transactionManager,
            Clock clock,
            Duration minInterval
    ) {
        if (minInterval == null || minInterval.isNegative()) {
            throw new IllegalArgumentException("Reconciliation min interval must not be negative");
        }
        this.repository = repository;
        this.repeatableReadTx = new TransactionTemplate(transactionManager);
        this.repeatableReadTx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.minInterval = minInterval;
    }

    public AuditSummaryView runReconciliation() {
        reconciliationLock.lock();
        try {
            return executeReconciliation();
        } finally {
            reconciliationLock.unlock();
        }
    }

    public AuditSummaryView getSummary() {
        Optional<AuditSummaryView> latest = repository.findLatest();
        if (latest.isPresent() && !isStale(latest.get())) {
            return latest.get();
        }

        boolean acquired = reconciliationLock.tryLock();
        if (!acquired) {
            if (latest.isPresent()) {
                return latest.get();
            }
            reconciliationLock.lock();
        }

        try {
            Optional<AuditSummaryView> refreshed = repository.findLatest();
            if (refreshed.isPresent() && !isStale(refreshed.get())) {
                return refreshed.get();
            }
            return executeReconciliation();
        } finally {
            reconciliationLock.unlock();
        }
    }

    private AuditSummaryView executeReconciliation() {
        return Objects.requireNonNull(repeatableReadTx.execute(status -> repository.insertReconciliation()));
    }

    private boolean isStale(AuditSummaryView summary) {
        return !clock.instant().isBefore(summary.executedAt().plus(minInterval));
    }
}
