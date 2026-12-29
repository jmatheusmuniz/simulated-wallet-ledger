package io.github.jmatheusmuniz.ledger.audit;

import java.time.Instant;

public record AuditSummaryView(
        long reconciliationId,
        Instant executedAt,
        int accounts,
        long transactions,
        int mismatchedAccounts,
        int unbalancedTransactions,
        long totalCents,
        boolean healthy
) {

    public static AuditSummaryView from(
            long reconciliationId,
            Instant executedAt,
            int accounts,
            long transactions,
            int mismatchedAccounts,
            int unbalancedTransactions,
            long totalCents
    ) {
        boolean healthy = mismatchedAccounts == 0 && unbalancedTransactions == 0 && totalCents == 0L;
        return new AuditSummaryView(
                reconciliationId,
                executedAt,
                accounts,
                transactions,
                mismatchedAccounts,
                unbalancedTransactions,
                totalCents,
                healthy
        );
    }
}
