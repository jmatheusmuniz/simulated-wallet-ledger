# ADR 0004: Database-Backed Idempotency Keys

- **Status:** Accepted
- **Date:** 2026-12-28

## Context

Payment and transfer requests can arrive more than once: double-clicks, mobile retries after timeouts, or proxy replays. Without idempotency, retrying a transfer moves money twice.

## Decision

Store idempotency records in PostgreSQL inside the **same database transaction** as the transfer (`READ COMMITTED`):

1. Primary key is `(user_id, key)`, so two different users reusing the same UUID do not collide or leak receipts.
2. Compute a canonical SHA-256 hex digest (`RequestHash`) over version tag, source account, destination account, amount in cents, and length-prefixed normalized description.
3. Claim the key **before** locking accounts:
   ```sql
   insert into idempotency_key (user_id, key, request_hash)
   values (:userId, :key, :requestHash)
   on conflict (user_id, key) do nothing
   ```
4. If the insert returns `1` row: execute the transfer (verifying source account ownership), link `transaction_id`, commit, and return `replayed = false`.
5. If the insert returns `0` rows: read the stored record. If `request_hash` differs, throw `IdempotencyConflictException` (mapped to HTTP `422` in the API stage). Otherwise reconstruct the receipt by joining `ledger_transaction` and `ledger_entry` and return `replayed = true` (HTTP `200` with `Idempotent-Replayed: true`).

## Key Trade-offs

- **PostgreSQL wait instead of HTTP `409`:** when two identical requests arrive concurrently, PostgreSQL blocks the second `INSERT ... ON CONFLICT DO NOTHING` until the first transaction commits or rolls back. The second request then either replays the committed receipt or executes cleanly if the first rolled back. No in-memory lock or `409` retry loop is required.
- **Failed transfers roll back the key:** insufficient funds, missing accounts, and authorization failures roll back the entire transaction, removing the row from `idempotency_key`. The client can safely retry with the same key after adding funds.
- **No cached JSON response column:** receipts are reconstructed straight from `ledger_transaction` and `ledger_entry`, avoiding duplicated state that could drift from the ledger.
- **Limitation:** weekly demo resets wipe `idempotency_key` along with all ledger tables; in a production system, keys would need an explicit retention TTL longer than client retry windows.
