# Production Deployment Guide

This project runs as a single Docker container on **Render** (free tier, 512 MB RAM, Virginia) connected to **Neon PostgreSQL 18** (free tier, US East / Virginia) with migrations and weekly resets driven by **GitHub Actions**.

Keeping both Render and Neon in Virginia matters: each transfer executes multiple SQL statements inside a transaction, so database round-trip latency dominates over visitor latency.

## 1. Provision Neon (PostgreSQL 18, `aws-us-east-1`)

1. Create a Neon project using **PostgreSQL 18** in **US East (N. Virginia)**.
2. Keep the owner connection string (with `sslmode=require`) for GitHub Actions migrations and weekly resets (`NEON_OWNER_DATABASE_URL`).
3. Create the least-privilege runtime role `wallet_app` (use a strong generated password, never commit it):

   ```sql
   create role wallet_app login password '<generated-password>';
   ```

4. Note the JDBC URL for the runtime service (non-pooled direct endpoint or verify prepared-statement/session behavior before using a pooler; append `?sslmode=require`):

   ```text
   jdbc:postgresql://<neon-host>/<db>?sslmode=require
   ```

5. Migrations and `db/grants.sql` run from GitHub Actions as the database owner — the runtime app only receives `wallet_app` credentials and cannot `UPDATE`/`DELETE`/`TRUNCATE` ledger history.

## 2. Provision Render (Docker, `virginia`, free plan)

1. Connect the repository to Render using [`render.yaml`](../render.yaml) (or create a Docker Web Service in **Virginia**, plan **Free**, health check path `/actuator/health`, **Auto-Deploy: Off** so deploys wait for Flyway migrations).
2. Configure the runtime environment variables:
   - `SPRING_FLYWAY_ENABLED=false`
   - `SESSION_COOKIE_SECURE=true`
   - `SPRING_DATASOURCE_HIKARI_MAX_POOL_SIZE=5`
   - `SPRING_DATASOURCE_URL=<jdbc url with sslmode=require>`
   - `SPRING_DATASOURCE_USERNAME=wallet_app`
   - `SPRING_DATASOURCE_PASSWORD=<wallet_app password>`
3. Copy the Render **Deploy Hook URL** and the public service URL (`https://<service>.onrender.com`).

> **Note on proxy headers:** `server.forward-headers-strategy: native` trusts Tomcat's default internal proxy ranges. Before relying on client IP rate limiting behind Render, verify which remote address Tomcat resolves for incoming requests through Render's load balancer.

> **Note on cold starts:** Render sleeps free instances after 15 minutes idle and Neon suspends after 5 minutes idle. `minimum-idle: 0`, `idle-timeout: 60000`, `keepalive-time: 0`, `spring.session.jdbc.cleanup-cron: "-"`, and `management.health.db.enabled: false` prevent background pings from keeping Neon awake. Run `scripts/smoke-test.mjs` (with `EXPECTED_REVISION=<commit-sha>`) after deploys to verify wake-up latency, `X-App-Revision`, and `GET /api/audit/summary`.

## 3. Configure GitHub Actions Secrets & Variable

In **Settings -> Secrets and variables -> Actions**:

- **Secrets:**
  - `NEON_OWNER_DATABASE_URL`: PostgreSQL URI for the owner role (`postgresql://...`).
  - `RENDER_DEPLOY_HOOK_URL`: Render deploy hook URL.
  - `DEMO_BASE_URL`: Public HTTPS URL of the Render service (no trailing slash).
- **Repository Variable:**
  - `DEPLOY_ENABLED`: set to `true` once Neon and Render are ready. Until then, `deploy.yml` and `reset-demo.yml` stay idle on pushes and schedules (they can still be run manually via `workflow_dispatch`).

## 4. Workflows

- **Deploy (`.github/workflows/deploy.yml`):** on push to `main` (or manual dispatch), runs `flyway:migrate` as owner, re-applies `db/grants.sql`, triggers the Render deploy hook, and executes `scripts/smoke-test.mjs`.
- **Weekly reset (`.github/workflows/reset-demo.yml`):** runs Mondays at `06:00 UTC` (and supports manual `workflow_dispatch`, since GitHub pauses scheduled workflows after 60 days without repo activity on public repos). Executes `db/reset-demo.sql` + `db/grants.sql` and verifies `/api/audit/summary` reports `healthy: true` and `totalCents: 0`.
