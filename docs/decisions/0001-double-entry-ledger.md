# ADR 0001: Double-Entry Append-Only Ledger

- **Status:** Accepted
- **Date:** 2026-12-28

## Context

A wallet that only runs `UPDATE account SET balance_cents = ...` loses the history of how a balance was reached. If a bug or crash updates only one side of a transfer, money appears or vanishes with no trail to detect or explain it.

## Decision

Model every balance change as an immutable double-entry transaction in PostgreSQL:

1. Each movement creates one `ledger_transaction` row and two `ledger_entry` rows with equal and opposite `amount_cents` values (one negative debit, one positive credit).
2. A single `ISSUER` account funds initial fictitious balances (`V4__seed_issuer_and_contacts.sql`). Because it is a real account in the same table, even sign-up credits sum to zero across all accounts.
3. Database rules in `V1__ledger.sql` and `V2__ledger_invariants.sql` plus least-privilege grants in `db/grants.sql` enforce append-only behavior: `V1__ledger.sql` defines `customer_balance_not_negative` to prevent negative customer balances, `V2__ledger_invariants.sql` adds triggers that reject `UPDATE` and `DELETE` on `ledger_transaction` and `ledger_entry` and a deferred constraint trigger checking that each transaction's entries sum to `0`, and the runtime role `wallet_app` has no DDL or delete permissions on ledger tables (`DELETE` is granted only on `spring_session` and `spring_session_attributes` for logout).
4. Keep `account.balance_cents` and `ledger_entry.balance_after_cents` stored alongside the immutable entries. Transfers read and update balances in `O(1)` under row locks, and cursor-paginated statements read running balances directly without summing history.

## Alternatives Considered

- **Single balance column without ledger entries:** simpler schema, but offers no audit trail, no running balance history, and no way to detect partial writes.
- **Computing balances on every read with `SUM(amount_cents)`:** avoids duplicated state, but gets slower as history grows and complicates row-level locking during transfers.

## Consequences and Trade-offs

- **Pros:** every balance can be proven from immutable entries, partial transfers cannot commit, and the public audit endpoint (`GET /api/audit/summary`) detects drift in a single `LEFT JOIN` reconciliation query under `REPEATABLE READ`.
- **Cons:** stored balances (`account.balance_cents` and `ledger_entry.balance_after_cents`) duplicate information derived from `amount_cents`, so the application must always update them in the same transaction and keep the reconciliation check active.
