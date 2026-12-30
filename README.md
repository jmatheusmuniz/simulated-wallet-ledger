# Simulated Wallet Ledger

A study project demonstrating a double-entry digital wallet with fictitious money that keeps balances exact under thousands of concurrent HTTP transfers.

[Leia em português](README.pt-BR.md)

> **Simulation notice:** This project uses 100% fictitious money for study. It is not a bank or a payment service, has no link to any company, and moves no real money. Do not enter personal data or reuse real passwords.

## Demo and concurrency report

- **Live demo:** [simulated-wallet-ledger.onrender.com](https://simulated-wallet-ledger.onrender.com) (free-tier Render hosting sleeps after about 15 minutes of inactivity; a cold wake takes roughly 30 to 60 seconds, while warm responses took 795 ms when checked; data resets weekly)
- **Public concurrency report:** [jmatheusmuniz.github.io/simulated-wallet-ledger](https://jmatheusmuniz.github.io/simulated-wallet-ledger/) (static HTML generated from the latest 10,000-transfer run on `main`; also saved as the `concurrency-report-10k` GitHub Actions artifact)

![Transfer flow and public zero-sum audit](docs/demo.gif)

## The problem

Under PostgreSQL's default `READ COMMITTED` isolation, naive balance updates lose writes when concurrent transfers read the same starting balance. Locking two accounts in inconsistent order (`A` then `B` versus `B` then `A`) triggers deadlocks (`40P01`). And retrying a timed-out HTTP request moves money twice unless the server tracks an idempotency key.

## The result

Measured by GitHub Actions workflow [`pages.yml`](.github/workflows/pages.yml) on commit [`1170088`](https://github.com/jmatheusmuniz/simulated-wallet-ledger/commit/1170088f6d23303d59fa3c4eb7c25401796caa2d) (run `52742122732`, `ubuntu-latest` with 2 CPUs, Java `25.0.5.1`, PostgreSQL `18.7`, seed `42`, 20 customer accounts seeded with `R$ 1,000.00` fictitious each).

| Metric | Naive (no lock, direct DB) | Ordered `FOR UPDATE` + Idempotency (HTTP) |
| --- | ---: | ---: |
| Requests sent | 500 | 11,000 (10,000 unique + 1,000 duplicate retries) |
| Max in-flight | 16 | 200 |
| Succeeded | 494 | 9,236 (`201`) |
| Replayed (blocked duplicates) | 0 | 940 (`200`, `Idempotent-Replayed: true`) |
| Insufficient funds | 2 | 824 (`422`) |
| Deadlocks (`40P01`) | 4 | 0 |
| Unexpected errors | 0 | 0 |
| Final customer total | `R$ 25,069.18` | `R$ 20,000.00` |
| Difference vs. `R$ 20,000.00` | **`+ R$ 5,069.18`** | **`R$ 0.00`** |
| Global sum (with `ISSUER`) | `+ R$ 5,069.18` | `R$ 0.00` |
| Mismatched accounts | 20 / 20 | 0 / 20 |
| Elapsed time | 3.4 s | 58.9 s (`186.75 req/s`) |
| HTTP latency (`p50` / `p95` / `p99` / `max`) | — | `961.3` / `2,290.9` / `3,080.2` / `5,090.2 ms` |
| Invariants passed | Failed | 8 / 8 |

The naive baseline calls the database directly with 500 transfers as a counterexample, so its elapsed time is not directly comparable to the full HTTP run (which goes through Spring Security, JDBC sessions, CSRF verification, and `Idempotency-Key` checks).

## How a transfer works

Every transfer runs in a single PostgreSQL transaction using `READ COMMITTED`. The server claims the idempotency key before acquiring row locks, then locks both accounts in ascending primary-key order so opposite transfers cannot deadlock.

```mermaid
sequenceDiagram
    participant C as Angular client
    participant A as Spring Boot API
    participant DB as PostgreSQL 18

    C->>A: POST /api/transfers (Cookie, X-XSRF-TOKEN, Idempotency-Key)
    A->>DB: BEGIN (READ COMMITTED)
    A->>DB: INSERT idempotency_key (user_id, key, request_hash) ON CONFLICT DO NOTHING
    alt Key already exists
        DB-->>A: 0 rows (waits if first tx is still in flight)
        A->>DB: SELECT stored request_hash and receipt
        alt Hash differs
            A-->>C: 422 Idempotency conflict
        else Hash matches
            A-->>C: 200 Receipt (Idempotent-Replayed: true)
        end
    else New key claimed
        DB-->>A: 1 row
        A->>DB: SELECT id, kind, balance_cents FROM account WHERE id IN (a, b) ORDER BY id FOR UPDATE
        A->>A: Verify ownership, account kinds, and sufficient funds
        A->>DB: UPDATE account SET balance_cents = balance_cents + delta RETURNING balance_cents
        A->>DB: INSERT ledger_transaction + 2 ledger_entry rows (-amount, +amount)
        A->>DB: UPDATE idempotency_key SET transaction_id = tx.id
        A->>DB: COMMIT (deferred trigger checks SUM(amount_cents) = 0)
        A-->>C: 201 Receipt
    end
```

## Design decisions

Each decision has a short note under `docs/decisions/` explaining what I chose and what I ruled out:

- [ADR 0001: Double-entry append-only ledger](docs/decisions/0001-double-entry-ledger.md) (instead of a mutable balance column or summing history on every read)
- [ADR 0002: Ordered pessimistic row locking](docs/decisions/0002-ordered-row-locking.md) (instead of unordered `FOR UPDATE` or `SERIALIZABLE` retry loops)
- [ADR 0003: Explicit SQL with `JdbcClient`](docs/decisions/0003-jdbc-client-over-jpa.md) (instead of JPA/Hibernate or jOOQ)
- [ADR 0004: Database-backed idempotency keys](docs/decisions/0004-idempotency.md) (instead of Redis locks or returning HTTP `409` on concurrent retries)
- [ADR 0005: Modular monolith in one deployable service](docs/decisions/0005-modular-monolith.md) (instead of microservices or separate frontend/backend hosts)

Additional docs: [DESIGN.md](DESIGN.md) covers the Terafox visual tokens, SVGs, and Apache-2.0 motion presets adapted from BamboUI; [docs/deploy.md](docs/deploy.md) documents Neon, Render, and GitHub Actions deployment.

## Running locally

Requirements: Docker (with Compose v2).

```bash
docker compose up -d --build --wait
```

Open `http://localhost:8080`. The container runs PostgreSQL 18, applies Flyway migrations `V1` through `V4`, serves the built Angular 22 app with per-request CSP nonces, and seeds three fictitious contacts (`ana`, `bruno`, `carla`).

Stop and remove the local volume when done:

```bash
docker compose down -v
```

To run the backend and frontend dev servers separately during edits:

```bash
docker compose up -d --wait postgres
# In backend/ (requires Java 25)
./mvnw spring-boot:run
# In frontend/ (requires Node 24)
npm ci && npm start
```

Then open `http://localhost:4200` (the Angular dev server proxies `/api` and `/actuator` to `http://127.0.0.1:8080`).

Windows PowerShell uses `.\mvnw.cmd` instead of `./mvnw`.

## Reproducing the concurrency test

With Docker running (Testcontainers starts a clean PostgreSQL 18 container):

```bash
cd backend
./mvnw --batch-mode test \
  -Dtest.excludedGroups= \
  -Dgroups=benchmark \
  -Dtest=HttpConcurrencyBenchmarkTest \
  -Dbenchmark.transfers=10000 \
  -Dbenchmark.maxInFlight=200 \
  -Dbenchmark.output=../reports/concurrency/report.json
```

Generate the standalone static HTML report from the repo root:

```bash
node --test scripts/generate-concurrency-report.test.mjs
node scripts/generate-concurrency-report.mjs reports/concurrency/report.json reports/concurrency/site
```

Open `reports/concurrency/site/index.html` in a browser. It has zero external scripts, fonts, or CDN calls.

## Security and privacy

Sessions are stored in PostgreSQL (`WALLET_SESSION`, `HttpOnly`, `SameSite=Lax`, `Secure` behind HTTPS). State-changing routes require Spring Security SPA CSRF tokens rotated on auth transitions. `SpaIndexController` generates a fresh 16-byte nonce per request for `<app-root ngCspNonce="...">`, allowing `style-src 'self' 'nonce-<X>'` with no `'unsafe-inline'`. Production connects as non-superuser `wallet_app` (`db/grants.sql`), and database triggers reject `UPDATE` and `DELETE` on ledger tables. Gitleaks scans every push and pull request.

See [SECURITY.md](SECURITY.md) for private vulnerability reporting and full scope details.

## Known limitations and next steps

- **Hot-account contention:** concurrent transfers touching the same account serialize on its row lock. Scaling a single account to thousands of transfers per second would need sharded sub-accounts or asynchronous settlement.
- **Single-instance rate limiting:** `RateLimiter` keeps counters in memory per process, which fits one free-tier container but would move to a shared store (or edge limit) with multiple instances.
- **Idempotency key retention:** the weekly reset clears `idempotency_key` with the rest of the demo data. A production ledger would keep keys with an explicit TTL longer than client retry windows.
- **Free-tier cold starts:** Render sleeps after roughly 15 minutes of inactivity, so the first request after idle takes 30 to 60 seconds.
- **Next steps:** test multi-instance rate limiting and add an explicit TTL cleanup job for `idempotency_key` instead of relying on demo resets.

## What I learned

- **Claiming idempotency before row locks keeps failure simple.** Putting `INSERT ... ON CONFLICT DO NOTHING` inside the same transaction lets PostgreSQL serialize duplicate requests automatically, and a rollback (such as insufficient funds) removes the key so the client can retry safely.
- **Checking deadlock counters through HTTP responses lies silently.** Spring Boot omits exception messages from HTTP 500 bodies by default, so looking for `"40P01"` in the response always reported `0`. Reading `pg_stat_database.deadlocks` caught that gap, and even then PostgreSQL 18 keeps pending stats in backend memory for 1 to 10 seconds until connections close (`softEvictConnections()`) and `pg_stat_clear_snapshot()` runs on every poll iteration.
- **Strict CSP with Angular requires coordinating server and build.** Setting `inlineCritical: false` removed build-time inline styles, and `SpaIndexController` injects a random `ngCspNonce` per request so runtime styles work without `'unsafe-inline'`. Dynamic pointer effects (`appSurfaceSheen` and landscape parallax) write CSS custom properties through CSSOM rather than inline HTML attributes.
- **Stored balances and append-only entries pair well when reconciled.** Keeping `balance_cents` and `balance_after_cents` makes transfers and cursor pagination fast, while `GET /api/audit/summary` runs a single `LEFT JOIN` reconciliation under `REPEATABLE READ` to catch drift.
- **Fixed seeds and counterexamples make concurrency tests honest.** Running the naive version alongside 11,000 real HTTP requests (200 virtual threads in flight) exposes lost updates and deadlocks immediately on every CI run.

## License

[MIT](LICENSE)
