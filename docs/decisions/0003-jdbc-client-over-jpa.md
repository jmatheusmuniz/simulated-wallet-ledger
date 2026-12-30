# ADR 0003: Explicit SQL with `JdbcClient` Over JPA/Hibernate

- **Status:** Accepted
- **Date:** 2026-12-28

## Context

The core transfer path depends on exact PostgreSQL statement ordering and locking semantics: inserting an idempotency key with `ON CONFLICT DO NOTHING`, locking two accounts in ascending `id` order with `FOR UPDATE`, performing relative balance updates with `RETURNING`, and running keyset-paginated statement reads against a composite index.

## Decision

Use Spring's `JdbcClient` with explicit SQL and Flyway-managed migrations instead of JPA/Hibernate.

## Alternatives Considered

- **JPA / Hibernate:** reduces boilerplate for CRUD-heavy applications, but hides SQL ordering, caches entity state inside the persistence context, adds dirty-checking and lazy-loading behavior, and requires native queries anyway for `ON CONFLICT DO NOTHING`, `RETURNING`, `ORDER BY id FOR UPDATE`, and window-function checks (`LAG()`).
- **jOOQ:** gives type-safe SQL, but adds code generation and extra build setup for a small schema of eight tables.

## Consequences and Trade-offs

- **Pros:** reviewers see the exact SQL that hits PostgreSQL right inside `WalletRepository`, `StatementRepository`, and `AuditRepository`. Locking order, index usage (`ledger_entry_statement`), and relative arithmetic (`balance_cents = balance_cents + :delta`) stay explicit with zero entity-cache drift.
- **Cons:** row mapping and parameter binding are written by hand, and SQL syntax errors are caught by Testcontainers integration tests rather than at compile time.
