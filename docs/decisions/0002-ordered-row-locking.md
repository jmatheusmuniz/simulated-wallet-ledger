# ADR 0002: Ordered Pessimistic Row Locking for Transfers

- **Status:** Accepted
- **Date:** 2026-12-28

## Context

Under PostgreSQL's default `READ COMMITTED` isolation level, a naive transfer that reads balances without locking, computes new balances in Java, and writes them back with `UPDATE account SET balance_cents = :newBalance` suffers from two bugs:

1. **Lost updates:** concurrent transfers reading the same starting balance overwrite each other, creating or destroying money even when the database rejects negative balances and checks double-entry sums per transaction.
2. **Deadlocks (`40P01`):** if one transaction locks Ana before Bruno while another locks Bruno before Ana, both block waiting for each other until PostgreSQL aborts one of them.

## Decision

Keep PostgreSQL's default `READ COMMITTED` isolation level and run every transfer inside one database transaction that:

1. Locks both accounts in ascending primary-key order before reading balances:
   ```sql
   select id, kind, balance_cents
     from account
    where id in (:firstId, :secondId)
    order by id
      for update
   ```
2. Checks account kinds and available funds against the locked rows.
3. Updates balances relatively (`balance_cents = balance_cents + :delta`) and returns the new balances.
4. Inserts the `ledger_transaction` row and both `ledger_entry` rows with those returned `balance_after_cents` values.

## Alternatives Considered

- **Unordered `FOR UPDATE`:** prevents lost updates, but opposite transfers (`A -> B` and `B -> A`) still deadlock under contention.
- **`SERIALIZABLE` with retries:** also preserves invariants, but with few heavily contended accounts it triggers frequent serialization failures and requires backoff/retry loops.
- **No locking (`NaiveTransferService`, test-only):** fails immediately under concurrent load (see measurements below).

## Measured Evidence

Run via `.\mvnw.cmd clean verify` against Testcontainers `postgres:18-alpine` (PostgreSQL 18.7), 20 customer accounts seeded with `100,000` cents each (`R$ 20,000.00` total), `500` random transfers (`100` to `20,000` cents), fixed seed `42`, `16` concurrent virtual threads (`Hikari maximum-pool-size=16`):

| Metric | Naive (no lock) | Ordered `FOR UPDATE` |
| --- | ---: | ---: |
| Requests sent | 500 | 500 |
| Succeeded | 472 | 490 |
| Insufficient funds | 4 | 10 |
| Deadlocks (`40P01`) | 24 | 0 |
| Unexpected errors | 0 | 0 |
| Final customer total | `R$ 26,774.22` (`2,677,422` cents) | `R$ 20,000.00` (`2,000,000` cents) |
| Difference | **`+R$ 6,774.22` (`+677,422` cents)** | **`R$ 0.00` (`0` cents)** |
| Global sum (with `ISSUER`) | `677,422` cents | `0` cents |
| Mismatched accounts | 20 / 20 | 0 / 20 |
| Unbalanced transactions | — (not checked) | 0 |
| Statement running-balance mismatches | — (not checked) | 0 |
| Elapsed time | 12,880 ms | 636 ms |

A second test fired 200 opposite transfers (`100` Ana→Bruno and `100` Bruno→Ana) behind a shared start latch with `16` virtual threads: `200` succeeded, `0` deadlocks, `0` errors, `0` statement mismatches.

## Consequences and Trade-offs

- **Pros:** simple SQL, zero deadlocks for two-account transfers, no application retry loop, and every account's `balance_after_cents` sequence stays consistent with `ledger_entry.id`.
- **Cons:** concurrent transfers touching the same hot account serialize on its row lock. That is acceptable for this workload; extreme hot-account throughput would require sharded/buffered sub-accounts or asynchronous settlement.
- **Note for Stage 4:** `idempotency_key` insertion must run before locking accounts so duplicate concurrent requests are deduplicated cleanly without holding account locks unnecessarily.
