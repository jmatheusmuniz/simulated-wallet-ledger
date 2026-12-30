# CLAUDE.md

`AGENTS.md` é uma cópia idêntica deste arquivo. Mudou um, copie para o outro.

## O que é

**`simulated-wallet-ledger`** — carteira digital simulada com livro contábil de partidas dobradas, contas fictícias, transferências idempotentes, extrato paginado e página pública de auditoria.

Todo o dinheiro é 100% fictício. O projeto não é banco nem instituição de pagamento e não tem relação com nenhuma empresa.

- **Repositório:** https://github.com/jmatheusmuniz/simulated-wallet-ledger
- **Demo no ar:** https://simulated-wallet-ledger.onrender.com
- **Relatório de concorrência:** https://jmatheusmuniz.github.io/simulated-wallet-ledger/

## Stack

- **Java 25** (Eclipse Temurin) + **Maven Wrapper** (`only-script`, Maven 3.9.16)
- **Spring Boot 4.2.1** (`webmvc`, `actuator`, `jdbc`, `flyway`, `security`, `session-jdbc`)
- **Spring Security 7.2.1** (`csrf.spa()`, `WALLET_SESSION` `HttpOnly` + `SameSite=Lax` + `Secure` em HTTPS, cabeçalhos CSP com nonce por requisição/`DENY`/`nosniff`/`no-referrer`)
- **Spring Session JDBC 4.2.0** + **SQL explícito com `JdbcClient`** (sem JPA/Hibernate)
- **PostgreSQL 18** (`postgres:18-alpine`) + **Flyway 12.11.0**
- **Testcontainers 2.0.5** + **JUnit Jupiter** + **Mockito** + **MockMvc**
- **Angular 22.3** (standalone, signals, zoneless) + **TypeScript 6.0** + **Vitest 5.0** + **`@fontsource-variable/inter`**
- **Docker** / Docker Compose + **GitHub Actions** (`backend`, `benchmark-short`, `docker`, `frontend`, `secrets` com Gitleaks)

## Estado atual

- **Backend:** monólito modular (`identity`, `wallet`, `statement`, `audit`, `security`, `web`) com migrações `V1`–`V4`, livro contábil imutável por gatilhos e papel restrito `wallet_app` (`db/grants.sql`). Transferências usam chave de idempotência (`INSERT ... ON CONFLICT DO NOTHING`) antes do bloqueio pessimista em ordem crescente de `id` (`FOR UPDATE`). Auditoria pública (`GET /api/audit/summary`) concilia saldos e transações em `REPEATABLE READ` com cache de 60 s.
- **Frontend:** sistema visual Terafox (`DESIGN.md`, `docs/design-system.svg`, SVGs próprios e `@fontsource-variable/inter` local), telas `/`, `/entrar`, `/inicio`, `/transferir`, `/extrato`, `/comprovante/:id` e `/auditoria`. Animações e micro-interações Apache-2.0 adaptadas do BamboUI + diretiva original MIT `[appSurfaceSheen]` via CSSOM, com suporte refinado a `prefers-reduced-motion` e zero estilos inline.
- **Produção e CI/CD:** `Dockerfile` multi-stage não-root (512 MB), `compose.yaml` full-stack, `render.yaml`, `deploy.yml` (Flyway + `db/grants.sql` + Render deploy hook + `smoke-test.mjs`), `reset-demo.yml` semanal e `docs/deploy.md`. Demo publicada no Render + Neon PostgreSQL 18 (`aws-us-east-1`).
- **Prova de concorrência:** `HttpConcurrencyBenchmarkTest` (`@Tag("benchmark")`, excluído do `verify` padrão) roda 10.000 transferências + 1.000 repetições via HTTP com *virtual threads* contra o contraejemplo ingênuo, usando `pg_stat_database.deadlocks` com `softEvictConnections()` e `pg_stat_clear_snapshot()` por iteração. O script `scripts/generate-concurrency-report.mjs` gera o relatório HTML estático sem JS/CDN (`pages.yml`, artefato `concurrency-report-10k`).
- **Documentação e governança:** `README.md`, `README.pt-BR.md`, `docs/demo.gif`, 5 ADRs (`docs/decisions/0001`–`0005`), `SECURITY.md`, `.github/dependabot.yml` (fixando `typescript < 6.1` para compatibilidade com `@angular/build` 22.3) e `.github/PULL_REQUEST_TEMPLATE.md`.

## Comandos

Em `frontend/`:

- Instalar dependências: `npm ci`
- Dev server (em `http://localhost:4200`, proxy `/api` e `/actuator` para `127.0.0.1:8080`): `npm start`
- Testes unitários (Vitest): `npm test -- --watch=false`
- Build de produção: `npm run build`

Em `backend/` (exige Docker ligado para Testcontainers):

- Suíte completa: `./mvnw verify` (Windows PowerShell: `.\mvnw.cmd verify`)
- Classe específica: `./mvnw test -Dtest=AuthAndAccessApiTest`
- Benchmark HTTP 10k (+ 1k repetições): `./mvnw --batch-mode test -Dtest.excludedGroups= -Dgroups=benchmark -Dtest=HttpConcurrencyBenchmarkTest -Dbenchmark.transfers=10000 -Dbenchmark.maxInFlight=200 -Dbenchmark.output=../reports/concurrency/report.json`
- API local (com Postgres ativo): `./mvnw spring-boot:run`

Na raiz:

- Stack completa (`http://localhost:8080`): `docker compose up -d --build --wait`
- Só o PostgreSQL: `docker compose up -d --wait postgres`
- Parar e remover volume: `docker compose down -v`
- Validar Compose: `docker compose config`
- Smoke test: `node scripts/smoke-test.mjs http://127.0.0.1:8080`
- Testar e gerar relatório HTML de concorrência: `node --test scripts/generate-concurrency-report.test.mjs && node scripts/generate-concurrency-report.mjs reports/concurrency/report.json reports/concurrency/site`
- Conferir migrações: `./backend/mvnw -f backend/pom.xml flyway:info -Dflyway.url=jdbc:postgresql://127.0.0.1:5432/wallet -Dflyway.user=wallet_owner -Dflyway.password=wallet_dev_password`

Notas técnicas:

- **PostgreSQL 18:** monte o volume da imagem oficial em `/var/lib/postgresql` (não `/var/lib/postgresql/data`).
- **Testcontainers 2.0:** use `org.testcontainers.postgresql.PostgreSQLContainer` (sem genérico `<?>`).
- **Produção (`render.yaml`):** `SESSION_COOKIE_SECURE=true`, `SPRING_FLYWAY_ENABLED=false`, Hikari `minimum-idle: 0` / `idle-timeout: 60000` / `keepalive-time: 0`, `spring.session.jdbc.cleanup-cron: "-"` e `management.health.db.enabled: false` para permitir hibernação do Neon.

## Estrutura do repositório

```text
.github/
  dependabot.yml
  PULL_REQUEST_TEMPLATE.md
  workflows/
    ci.yml / deploy.yml / pages.yml / reset-demo.yml
backend/
  .mvn/wrapper/maven-wrapper.properties
  mvnw / mvnw.cmd / mvnwDebug / mvnwDebug.cmd
  pom.xml
  src/main/java/io/github/jmatheusmuniz/ledger/
    SimulatedWalletLedgerApplication.java
    audit/      AuditController, AuditRepository, AuditService, AuditSummaryView
    identity/   AuthController, AuthenticatedUser, IdentityRepository, IdentityService, exceções
    security/   ApiExceptionHandler, RateLimiter, RateLimitExceededException, SecurityConfig
    statement/  StatementController, StatementEntryView, StatementPage, StatementRepository, StatementService
    wallet/     Money, RequestHash, TransferController, TransferService, WalletRepository, DTOs e exceções
    web/        SpaIndexController
  src/main/resources/
    application.yaml
    db/migration/
      V1__ledger.sql / V2__ledger_invariants.sql / V3__spring_session.sql / V4__seed_issuer_and_contacts.sql
  src/test/java/io/github/jmatheusmuniz/ledger/
    AuthAndAccessApiTest / HealthEndpointTest / LedgerPermissionsIntegrationTest
    LedgerSchemaIntegrationTest / SpaServingAndCspTest / StatementAndAuditApiTest / TestcontainersConfiguration
    audit/      AuditServiceTest
    security/   RateLimiterTest
    statement/  StatementServiceTest
    wallet/     HttpConcurrencyBenchmarkTest, IdempotencyIntegrationTest, MoneyTest,
                NaiveTransferIntegrationTest, NaiveTransferService, RequestHashTest,
                TransferConcurrencyIntegrationTest, TransferServiceTest
db/
  grants.sql / reset-demo.sql
docs/
  demo.gif / deploy.md / design-system.svg
  decisions/
    0001-double-entry-ledger.md
    0002-ordered-row-locking.md
    0003-jdbc-client-over-jpa.md
    0004-idempotency.md
    0005-modular-monolith.md
frontend/
  angular.json / package.json / package-lock.json / proxy.conf.json / tsconfig*.json
  public/
    brand-wordmark.svg / ledger.svg
  src/
    index.html / main.ts / styles.scss
    app/
      app.config.ts / app.routes.ts / app.ts / app.html / app.scss / app.spec.ts
      core/     api.models.ts, audit/session/statement/transfer services, auth.guard.ts, money.ts (+ *.spec.ts)
      shared/   entry-list.*, expired-session.ts, feedback.ts, focus-on-render.ts, receipt-details.*,
                signed-amount.*, surface-sheen.{ts,spec.ts}, landscape/, simulation-notice/
      pages/    audit/, entry/, home/, login/, receipt/, statement/, transfer/ (+ *.spec.ts)
scripts/
  generate-concurrency-report.mjs / generate-concurrency-report.test.mjs
  parse-pg-url.mjs / smoke-test.mjs
.dockerignore / .env.example / .gitattributes / .gitignore
AGENTS.md / CLAUDE.md / DESIGN.md / Dockerfile / compose.yaml / LICENSE / render.yaml
README.md / README.pt-BR.md / SECURITY.md
```

## Regras do projeto

- **Idioma:** código, testes, SQL, API, ADRs, PRs e commits em **inglês**; telas em **português do Brasil**; README em inglês (`README.md`) e português (`README.pt-BR.md`); `CLAUDE.md` e `AGENTS.md` idênticos em **português do Brasil**.
- **Aviso de simulação:** obrigatório no rodapé de todas as telas, na tela de entrada e no topo dos READMEs. Não use nome, cor ou logotipo de bancos reais nem marcas de arranjos de pagamento reais. Exiba sempre `"fictícios"` junto aos saldos (ex.: `"R$ 1.000,00 fictícios"`).
- **Dinheiro em centavos:** valores monetários são sempre inteiros em centavos (`long` no Java, `bigint` no SQL). Nunca use `double` ou `float`.
- **Segurança e privacidade:** nunca adicione dados pessoais, senhas ou segredos ao código, docs ou commits. Mantenha a CSP estrita com nonce por requisição (zero `style=`/`<script>` inline) e rode os testes e o build antes de abrir PR.
