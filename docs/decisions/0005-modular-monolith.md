# ADR 0005: Modular Monolith in One Deployable Service

- **Status:** Accepted
- **Date:** 2026-12-28

## Context

The application serves four domain areas (`identity`, `wallet`, `statement`, `audit`), static Angular assets with a per-request CSP nonce (`web`), and security configuration (`security`). It also targets free-tier hosting with a 512 MB memory limit and a single PostgreSQL database.

## Decision

Ship one Spring Boot application structured into focused domain packages, serving both the REST API and the built Angular SPA, backed by one PostgreSQL 18 database.

## Alternatives Considered

- **Separate microservices (auth, ledger, statement, audit):** forces distributed transaction coordination (sagas, outbox tables, or retries) across idempotency, balance updates, and double-entry inserts. It also multiplies container memory, deployment pipelines, and network failure modes without any load justifying the split.
- **Separate static frontend host plus API host:** complicates cross-origin session cookies (`SameSite=Lax`), CSRF headers, and CSP nonce injection, and introduces extra cold-start/CORS configuration.

## Consequences and Trade-offs

- **Pros:** one ACID database transaction covers idempotency claiming, account locking, balance updates, and double-entry inserts. Local setup is one `docker compose up -d --build --wait`. The production container uses ~218 MiB of a 512 MiB memory limit. Same-origin serving keeps `HttpOnly` + `SameSite=Lax` cookies and per-request `ngCspNonce` CSP simple.
- **Cons:** all modules scale together and share one database connection pool. Splitting hot read traffic (statements or audit) or isolating write throughput would come later, only after real contention measurements call for it.
