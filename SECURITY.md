# Security Policy

Simulated Wallet Ledger is a study project. All balances and transfers are 100% fictitious. Do not use real personal data or passwords you use anywhere else.

## Supported versions

Only the current `main` branch receives fixes.

## Reporting a vulnerability

Please report security issues privately through GitHub Security Advisories instead of opening a public issue:

`https://github.com/jmatheusmuniz/simulated-wallet-ledger/security/advisories/new`

Include the affected route or file, steps to reproduce locally, and the impact.

## Implemented controls

- **Passwords:** BCrypt (default strength, plus an explicit 72-byte UTF-8 check on both sign-up and sign-in).
- **Sessions:** PostgreSQL-backed Spring Session JDBC with cookie `WALLET_SESSION` (`HttpOnly`, `SameSite=Lax`, `Secure` in production via HTTPS / `SESSION_COOKIE_SECURE=true`) and session ID rotation on login, sign-up, and demo creation.
- **CSRF:** Spring Security SPA CSRF (`csrf.spa()`) using cookie `XSRF-TOKEN` and header `X-XSRF-TOKEN`, rotated on authentication transitions and cleared on logout.
- **Content Security Policy:** `SpaIndexController` generates a 16-byte `SecureRandom` nonce per request on `<app-root ngCspNonce="...">`, serving a single `Content-Security-Policy` header with `style-src 'self' 'nonce-<X>'` and zero `'unsafe-inline'`.
- **Database least privilege:** production connects as `wallet_app` (`rolsuper = false`, `neon_superuser = false`), granted only the required table/sequence privileges in `db/grants.sql` (`DELETE` and `UPDATE` on ledger tables denied by both grants and triggers).
- **Rate limiting:** per-client in-memory rate limits on authentication and recipient lookup endpoints.
- **Secret scanning:** Gitleaks runs on every pull request and push to `main`.
- **Authorization:** transfer receipts (`GET /api/transfers/{id}`) return `404` when requested by anyone other than the sender or recipient; public audit (`GET /api/audit/summary`) returns aggregate totals only.

## Scope notes

- Rate limiting is in-memory per instance (sufficient for the single-instance free-tier demo).
- Demo accounts and data are reset weekly via `.github/workflows/reset-demo.yml`.
- Please do not run load tests or automated vulnerability scanners against the public Render demo (`simulated-wallet-ledger.onrender.com`); reproduce locally with `docker compose up` instead.
