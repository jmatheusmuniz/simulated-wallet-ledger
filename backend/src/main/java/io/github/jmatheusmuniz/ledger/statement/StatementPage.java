package io.github.jmatheusmuniz.ledger.statement;

import java.util.List;

public record StatementPage(
        List<StatementEntryView> items,
        Long nextBefore,
        boolean hasMore
) {
}
