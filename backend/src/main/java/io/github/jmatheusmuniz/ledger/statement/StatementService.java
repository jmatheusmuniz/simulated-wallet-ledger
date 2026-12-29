package io.github.jmatheusmuniz.ledger.statement;

import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class StatementService {

    static final int DEFAULT_LIMIT = 20;
    static final int MIN_LIMIT = 1;
    static final int MAX_LIMIT = 100;

    private final StatementRepository repository;

    public StatementService(StatementRepository repository) {
        this.repository = repository;
    }

    public StatementPage getStatement(long accountId, Long beforeEntryId, Integer requestedLimit) {
        int limit = requestedLimit == null ? DEFAULT_LIMIT : requestedLimit;
        if (limit < MIN_LIMIT || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("Limit must be between 1 and 100");
        }
        if (beforeEntryId != null && beforeEntryId <= 0) {
            throw new IllegalArgumentException("Cursor 'before' must be positive");
        }

        List<StatementEntryView> rows = repository.findEntries(accountId, beforeEntryId, limit + 1);
        boolean hasMore = rows.size() > limit;
        List<StatementEntryView> items = hasMore ? List.copyOf(rows.subList(0, limit)) : List.copyOf(rows);
        Long nextBefore = hasMore ? items.getLast().entryId() : null;
        return new StatementPage(items, nextBefore, hasMore);
    }
}
