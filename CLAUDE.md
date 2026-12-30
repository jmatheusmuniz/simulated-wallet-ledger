# CLAUDE.md

`AGENTS.md` é uma cópia exata deste arquivo, para Codex e Antigravity. Mudou um, copie para o outro.

## O que é

**`simulated-wallet-ledger`** — carteira digital simulada com livro contábil de partidas dobradas, contas fictícias, transferências idempotentes, extrato paginado e página pública de auditoria.

Todo o dinheiro é 100% fictício. O projeto não é banco nem instituição de pagamento e não tem relação com nenhuma empresa.

O plano local está em `2 - Carteira digital simulada - plano.md` (ignorado pelo Git).
Repositório no GitHub: `https://github.com/jmatheusmuniz/simulated-wallet-ledger` (privado por enquanto).

## Stack

- **Java 25** (Eclipse Temurin)
- **Spring Boot 4.2.1** (`webmvc`, `actuator`, `jdbc`, `flyway`, `security`, `session-jdbc` e respectivos `*-test`)
- **Spring Security 7.2.1** (`csrf.spa()`, cookie `WALLET_SESSION` `HttpOnly` + `SameSite=Lax`, cabeçalhos CSP/`DENY`/`nosniff`/`no-referrer`)
- **Spring Session JDBC 4.2.0** (tabelas `spring_session` e `spring_session_attributes` via Flyway)
- **SQL explícito com `JdbcClient`** (sem JPA/Hibernate)
- **PostgreSQL 18** (`postgres:18-alpine`, `PostgreSQL 18.7`) + **Flyway 12.11.0** (`flyway-database-postgresql`)
- **Testcontainers 2.0.5** (`testcontainers-junit-jupiter`, `testcontainers-postgresql`, import `org.testcontainers.postgresql.PostgreSQLContainer` com `@ServiceConnection`)
- **Angular 22.3** + **TypeScript 6.0** + **Vitest 5.0** + **`@fontsource-variable/inter`** (Etapas 7 e 8; `@angular/material` removido na Etapa 7 por não ter uso — readicionar só se a Etapa 8 usar componentes Material)
- **Maven Wrapper** (`./mvnw` / `mvnw.cmd`, Maven 3.9.16, `only-script`)
- **JUnit Jupiter 6.1.3** + **Mockito** + **MockMvc**
- **Docker** / Docker Compose + **GitHub Actions** (jobs `backend`, `frontend` e `secrets` com Gitleaks)

## Estado atual

- **Etapa 0 concluída** (`f4da1bb`, `487420d`, `dd30f57` na `main`): JDK 25 (Temurin), Maven Wrapper (`only-script`, Maven 3.9.16), tipo `Money` em centavos e `MoneyTest`.
- **Etapa 1 concluída** (`39331a5`, `96a62e5`, `ccd283d` na `main`, CI `52407392116` verde em 39 s): Spring Boot 4.2.1 mínimo, `/actuator/health`, `compose.yaml` (Postgres 18), `.gitattributes` e `.github/workflows/ci.yml`.
- **Etapa 2 concluída** (PR #1 mergeado em `2bbf625`): JDBC, Flyway `12.11.0`, Testcontainers `2.0.5`, `V1__ledger.sql`, `V2__ledger_invariants.sql`, `db/grants.sql` e testes de schema/permissões (41/41).
- **Etapa 3 concluída** (PR #2 mergeado em `83c5c37`): transferência ingênua vs `FOR UPDATE` em ordem de `id` e ADR `docs/decisions/0002-ordered-row-locking.md` (50/50).
- **Etapa 4 concluída** (PR #3 mergeado em `ac9429f` + PR #4 mergeado em `c16a37b`): `RequestHash`, idempotência no `WalletRepository`/`TransferService`, 3 rodadas de `ponytail-review` (`no findings` na rodada 3), ADR `docs/decisions/0004-idempotency.md` (61/61).
- **Etapa 5 concluída** (28/12/2026, PR #5 mergeado em `969e2eb` + PR #6 mergeado em `dc947f4` com `ponytail-review (round 2): no findings`):
  - Spring Security `7.2.1` (`csrf.spa()` com `CsrfTokenRepository` explícito e rotação de `XSRF-TOKEN` em login/cadastro/demo/logout, `DispatcherType.ERROR` liberado, cabeçalhos CSP/`nosniff`/`DENY`/`no-referrer`, erros `application/problem+json`), Spring Session JDBC `4.2.0` (`V3__spring_session.sql`, `AuthenticatedUser` implementa `Principal` para gravar `handle` em `PRINCIPAL_NAME`, `WALLET_SESSION` via `CookieSerializer` lendo `server.servlet.session.cookie.*` com `secure: ${SESSION_COOKIE_SECURE:}` anulável para herdar `request.isSecure()` (necessário também em MockMvc porque o Boot 4.2 trata `MockServletContext` como WAR), `forward-headers-strategy: native`), seed idempotente `ISSUER` + `ana`/`bruno`/`carla` em `V4__seed_issuer_and_contacts.sql` (fonte única, `db/seed.sql` removido), e grants de sessão em `db/grants.sql`.
  - Pacote `identity/` (`AuthenticatedUser`, `IdentityRepository`, `IdentityService` com `TransactionTemplate` só após BCrypt, reserva de `demo_` e `issuer`, limite UTF-8 de 72 bytes também no login, `AuthController`), `security/` (`SecurityConfig`, `RateLimiter`, `ApiExceptionHandler`) e API de transferências (`TransferController`, `TransferReceiptView`, `TransferNotFoundException`).
  - Endpoints: `GET /api/csrf`, `POST /api/demo-sessions`, `POST /api/users`, `POST /api/session`, `DELETE /api/session`, `GET /api/me`, `GET /api/contacts`, `GET /api/recipients/{handle}`, `POST /api/transfers`, `GET /api/transfers/{id}` (retorna `404` para terceiros e nunca expõe o saldo da contraparte).
  - Testes: `RateLimiterTest`, `AuthAndAccessApiTest` (cobrindo `X-Forwarded-For` falsificado, `Secure` automático, `changeSessionId()`, handles reservados, fronteira de 72 bytes e limpeza de `XSRF-TOKEN`), `HealthEndpointTest` e `LedgerPermissionsIntegrationTest` (cobrindo `spring_session`).
- **Etapa 6 concluída** (28/12/2026, PR #7 mergeado em `e7c39e0` com `ponytail-review (round 2): no findings`):
  - Pacote `statement/` (`StatementEntryView`, `StatementPage`, `StatementRepository` com duas variantes SQL sem parâmetro nulo para usar `ledger_entry_statement` e timestamp `t.created_at` igual ao comprovante, `StatementService` com paginação por cursor `before` + `limit` 1..100 e fetch `limit + 1`, `StatementController` em `GET /api/statement`).
  - Pacote `audit/` (`AuditSummaryView`, `AuditRepository` com `INSERT ... SELECT` O(N) via `LEFT JOIN` único sobre `ledger_transaction` e verificação de partidas dobradas em paridade com `V2__ledger_invariants.sql`, `AuditService` com `TransactionTemplate` em `ISOLATION_REPEATABLE_READ`, lock single-flight e relógio único `clock.instant()` gravado em `executed_at`, `AuditController` público em `GET /api/audit/summary` expondo apenas totais).
  - Testes: `StatementServiceTest`, `AuditServiceTest`, `StatementAndAuditApiTest` (paginação completa, saldo corrido, isolamento, cache da reconciliação, detecção de saldo corrompido, transação desbalanceada e banco vazio) e `LedgerPermissionsIntegrationTest` (executando `AuditRepository.insertReconciliation(Instant)` como `wallet_app` e bloqueando `UPDATE`/`DELETE` em `reconciliation`).
- **Etapa 7 concluída** (28/12/2026, PR #8 mergeado em `0cc949f` + PR #9 mergeado em `dc52014`):
  - Base **Angular 22.3** (standalone, signals, zoneless) + **TypeScript 6.0** + **Vitest 5.0** + `@fontsource-variable/inter` (self-hosted, `inlineCritical: false` em produção para compatibilidade com CSP `default-src 'self'`), proxy `/api` e `/actuator` em `frontend/proxy.conf.json`, e job `frontend` no `.github/workflows/ci.yml` (`actions/setup-node` fixado por SHA, Node 24).
  - Design **Terafox** documentado em `DESIGN.md` e `docs/design-system.svg` (implementado por Codex `gpt-6.3-astra` em `high`): azul-petróleo profundo, ciano suave, laranja quente, ícone SVG próprio (`frontend/public/ledger.svg`, duas páginas espelhadas formando a raposa), marca vetorial no cabeçalho (`frontend/public/brand-wordmark.svg`), paisagem ilustrada com raposa e paralaxe, animações discretas com `prefers-reduced-motion`, ícones SVG inline e simulador interativo de partidas dobradas na entrada.
  - `core/` (`api.models.ts`, `money.ts` em centavos inteiros + `utf8ByteLength`, `session.service.ts` com `HttpXsrfTokenExtractor`, `establishSession` e proteção contra respostas atrasadas, `statement.service.ts`, `auth.guard.ts`), `shared/` (`simulation-notice` obrigatório em todas as telas, `landscape`, `feedback`) e `pages/` (`entry`, `login` com toggle Entrar/Criar conta, `home` com saldo `"fictícios"` e 4 estados nos últimos 5 lançamentos sem vazar descrição em inglês do `INITIAL_CREDIT`).
  - Verificação: 49/49 Vitest, build de produção sem avisos (365,62 kB raw), 87/87 backend e E2E real no Chromium contra Postgres 18 + Spring Boot + proxy do Angular.
- **Etapa 8 concluída** (29/12/2026, PR #10 mergeado em `ec91a92` + PR #11 mergeado em `46e5507` com `ponytail-review (round 2): no findings`):
  - `core/`: contratos DTO (`ContactView`, `CreateTransferPayload`, `TransferResponse`, `TransferReceiptView extends TransferResponse`, `AuditSummary`), parser inteiro `parseBrlToCents` (com `BigInt`, rejeitando `0.500`/`0.001`/`00.500`), `formatDateTimePtBr`, `isUuid`, `SessionService.ensureCsrfToken(force)` + `updateBalance`, `TransferService` (`Idempotency-Key`, `Idempotent-Replayed: true`, refresh de CSRF em `403`, delegando erros genéricos a `mapApiError`), `StatementService.getPage(before, limit)` e `AuditService.getSummary()`.
  - `shared/`: `entry-list`, `receipt-details`, `signed-amount`, `focus-on-render` e `expired-session`.
  - `pages/` (Terafox por Codex `gpt-6.3-astra` em `high`): `/transferir` (`TransferPage`), `/comprovante/:id` (`ReceiptPage`), `/extrato` (`StatementPage`), `/auditoria` (`AuditPage`, pública) e `HomePage` com links para `/comprovante/:id`; `pages/placeholder/` removido.
  - Verificação: 102/102 Vitest (15 arquivos), build de produção sem avisos (402,56 kB raw, zero `<style>`/`<script>` inline), 28 verificações responsivas (320–1280 px) e E2E real no Chromium contra Postgres 18 + Spring Boot + Angular.
- **Etapa 9 concluída e no ar** (30/12/2026, PR #12 mergeado em `913ab62` com `ponytail-review (round 2): no findings`):
  - **SPA + CSP estrita com nonce:** `web/SpaIndexController.java` serve `index.html` nas rotas explícitas da SPA injetando nonce aleatório por requisição em `<app-root ngCspNonce="...">`, `Cache-Control: no-store`, cabeçalho único `Content-Security-Policy` (`style-src 'self' 'nonce-<X>'`, zero `'unsafe-inline'`) e `X-App-Revision` (`RENDER_GIT_COMMIT`).
  - **Docker e Compose full-stack:** `Dockerfile` multi-stage (usuário não-root `app` sem `chown -R`, `-XX:MaxRAMPercentage=50.0`, imagem `373 MB`, RAM `217,6 MiB / 512 MiB`), `compose.yaml` (`mem_limit: 512m`), `render.yaml`, `flyway-maven-plugin`, `db/reset-demo.sql`, `scripts/smoke-test.mjs`, `scripts/parse-pg-url.mjs`, `deploy.yml`, `reset-demo.yml` e `docs/deploy.md`.
  - **Publicado em produção:** https://simulated-wallet-ledger.onrender.com (Render Docker free, Virgínia) + Neon PostgreSQL 18 (`aws-us-east-1`, papel `wallet_app` sem superuser, Flyway v1–v4, `db/grants.sql` em transação única). `DEPLOY_ENABLED=true`, `smoke-test.mjs` verde (`wakeMs: 993`, `X-App-Revision=913ab62`), `WALLET_SESSION` (`Path=/; Secure; HttpOnly; SameSite=Lax`) e Chromium ao vivo com `cspViolations: 0`.
- **Etapa 10 concluída** (30/12/2026, PR #13 mergeado em `0187ed1` + PR #14 mergeado em `a0e7727` + PR #15 mergeado em `06b0010` com `ponytail-review (round 1): no findings`):
  - **Benchmark HTTP real (`@Tag("benchmark")`):** `HttpConcurrencyBenchmarkTest.java` excluído da suíte padrão em `backend/pom.xml` (`<test.excludedGroups>benchmark</test.excludedGroups>`). Roda primeiro a prova real via `HttpClient` + *virtual threads* (10.000 transferências + 1.000 repetições = 11.000 requisições HTTP com sessão JDBC, CSRF e `Idempotency-Key`, `maxInFlight: 200`, `seed: 42`) e depois o contraejemplo ingênuo (`NaiveTransferService`, 500 pedidos, `maxInFlight: 16`) — ordem invertida na PR #14 para que deadlocks do lado ingênuo não vazem para `pg_stat_database.deadlocks`. Confere 8 invariantes por SQL independente + `GET /api/audit/summary` (timeout 15 s, registra erro sem abortar antes de gravar `report.json`), grava latência no `finally` e usa `HikariDataSource.getHikariPoolMXBean().softEvictConnections()` + poll limitado (2 s) em `pg_stat_activity` com `pg_stat_clear_snapshot()` por iteração (PR #15) antes de ler `pg_stat_database.deadlocks`.
  - **Resultado local real (Windows 11 amd64, 16 CPUs, JDK 25.0.5.1, PostgreSQL 18.7):**
    - Ingênua (500 pedidos, `maxInFlight: 16`): `R$ 24.604,67` (`+ R$ 4.604,67` inventados), `20` contas divergentes, `12` deadlocks, `7.714 ms`.
    - Bloqueio em ordem + idempotência (11.000 HTTP, `maxInFlight: 200`): `9.276` feitas (`201`), `925` repetidas barradas (`200`), `799` sem saldo (`422`), `0` deadlocks, `0` erros, **`R$ 20.000,00` exatos**, soma geral `R$ 0,00`, `auditHealthy: true`, `20.682 ms` (`531,86 req/s`, `p50: 334,22 ms`, `p95: 702,66 ms`, `p99: 964,12 ms`, `máx: 1.473,41 ms`), **8/8 invariantes aprovadas**.
  - **Relatório HTML Terafox e GitHub Pages:** `scripts/generate-concurrency-report.mjs` (Node 24, zero deps, design por **Claude Opus 5.6 `high`** porque `gpt-6.3-astra` estava indisponível no Codex) gera `index.html` autônomo (sem `<script>` e sem CDN, com escape HTML estrito, gráficos SVG inline, comparação lado a lado e aviso de simulação), `report.json` e `.nojekyll`. Testes em `scripts/generate-concurrency-report.test.mjs` (`8/8`). Link externo adicionado em `frontend/src/app/pages/audit/audit-page.html`.
  - **CI e Pages:** job `benchmark-short` (1.000 transferências) em `.github/workflows/ci.yml` e `.github/workflows/pages.yml` (10.000 transferências; `Test report generator` logo após `setup-node`; artefatos de diagnóstico retidos com `!cancelled() && hashFiles(...) != ''`; `upload-pages-artifact` em `success()` e `pages: write` / `id-token: write` só em `deploy-pages`, guardado por `vars.PAGES_ENABLED == 'true'` ou `workflow_dispatch`).
- **Animações e micro-interações BamboUI concluídas** (30/12/2026, PR #16 mergeado em `52947f0` + PR #17 mergeado em `1170088` com `ponytail-review (round 1): no findings`):
  - Portados curvas, durações e keyframes **Apache-2.0** do `Scrakk-Team/bamboui` (`--ease-out-cubic`, `--ease-out-back`, `--ease-in-cubic`, `--ease-ripple`, `fade_up`, `stagger_up`, `glass_reveal`, `pop_in`, `slide_in`, `scale_fade`/`dismiss`, `shake`, `press_compress`, `hover_nudge`, `tap_pop`, `ripple_expand`) para `frontend/src/styles.scss` e templates/estilos dos componentes, mantendo paleta Terafox, orçamento `< 4 kB` por SCSS e CSP estrita (`ngCspNonce`, zero `style=` inline).
  - Momento focal na entrada (`entry-page`): viga de partidas dobradas inclina e estabiliza (`-1.8° → 0.9° → 0°` em `360ms`) sem interpolar os valores monetários. Barras de progresso do fluxo `/transferir` preenchem da esquerda para a direita (`260ms`, com `grid-template-rows: 1fr auto` para manter a trilha alinhada). Diretiva original MIT `[appSurfaceSheen]` (`frontend/src/app/shared/surface-sheen.ts` + `surface-sheen.spec.ts`) aplica brilho sutil ao mouse via CSSOM. `.stagger-up` limita o atraso em `210ms` a partir do 8º item. `prefers-reduced-motion` mantém feedback curto de cor/opacidade (`120ms ease-out`) e spinner estático em reticências, com reset de `transform` restrito aos controles interativos. `DESIGN.md` atualizado.
  - Implementado por **Claude Opus 5.6 (`high`)** enquanto `gpt-6.3-astra` seguia indisponível no Codex. Verificado: `109/109` Vitest (16 arquivos), build de produção `0` erros / `0` avisos (`407,31 kB`), e 56 medições Playwright/Chromium (`7` rotas × `4` larguras × `2` modos de movimento) com `0 px` overflow e `0` erros de CSP.
- **Etapa 11 — Parte A (acabamento pré-abertura)** (30/12/2026, PR #18 mergeado em `b89f680` + PR de ajuste de docs):
  - ADRs restantes (`0001-double-entry-ledger.md`, `0003-jdbc-client-over-jpa.md`, `0005-modular-monolith.md`), `SECURITY.md`, `.github/dependabot.yml`, `.github/PULL_REQUEST_TEMPLATE.md`, `docs/demo.gif` gravado ao vivo contra `docker compose up -d --build --wait`, e READMEs humanizados em inglês (`README.md`) e português (`README.pt-BR.md`) com números da execução `52742122732` (`1170088`) do `pages.yml`.
- **Próximo passo:** após merge da PR de ajuste de docs e aval do dono, definir descrição/tópicos, tornar o repositório público, ativar GitHub Pages + `PAGES_ENABLED=true` e disparar `pages.yml`.

## Comandos

Em `frontend/`:

- Instalar dependências: `npm ci`
- Dev server (com proxy `/api` e `/actuator` para `127.0.0.1:8080`): `npm start`
- Testes unitários (Vitest): `npm test -- --watch=false`
- Build de produção: `npm run build`

Em `backend/`:

- Windows (PowerShell): `.\mvnw.cmd verify` (exige Docker Desktop ligado por causa dos testes com Testcontainers)
- Linux/macOS: `./mvnw verify`
- Rodar só uma classe de teste: `.\mvnw.cmd test -Dtest=AuthAndAccessApiTest`
- Rodar o benchmark HTTP de 10.000 transferências (+ 1.000 repetições): `.\mvnw.cmd --batch-mode test "-Dtest.excludedGroups=" "-Dgroups=benchmark" "-Dtest=HttpConcurrencyBenchmarkTest" "-Dbenchmark.transfers=10000" "-Dbenchmark.maxInFlight=200" "-Dbenchmark.output=../reports/concurrency/report.json"`
- Subir a API localmente (com `docker compose up -d --wait` antes): `.\mvnw.cmd spring-boot:run`

Na raiz (stack completa local e smoke test):

- Subir stack de produção (Postgres 18 + imagem Docker `app`): `docker compose up -d --build --wait`
- Subir só o banco: `docker compose up -d --wait postgres`
- Parar tudo: `docker compose down` (ou `down -v` para limpar volume)
- Validar config: `docker compose config`
- Smoke test contra instância local ou publicada: `node scripts/smoke-test.mjs http://127.0.0.1:8080`
- Gerar relatório HTML de concorrência (e testar o gerador): `node --test scripts/generate-concurrency-report.test.mjs` e `node scripts/generate-concurrency-report.mjs reports/concurrency/report.json reports/concurrency/site`
- Conferir migrações via Maven plugin: `.\mvnw.cmd -f backend\pom.xml flyway:info -Dflyway.url=jdbc:postgresql://127.0.0.1:5432/wallet -Dflyway.user=wallet_owner -Dflyway.password=wallet_dev_password`
- Guia de deploy (Neon + Render + GitHub Actions): `docs/deploy.md`
- **Nota Postgres 18:** o volume da imagem oficial `postgres:18` deve ser montado em `/var/lib/postgresql` (não `/var/lib/postgresql/data`).
- **Nota Testcontainers 2.0:** use `testcontainers-postgresql` e `org.testcontainers.postgresql.PostgreSQLContainer` (sem genérico `<?>`).
- **Nota produção:** com `server.servlet.session.cookie.secure: ${SESSION_COOKIE_SECURE:}` vazio, o cookie `WALLET_SESSION` herda `request.isSecure()` automaticamente atrás de HTTPS; em produção (`render.yaml`), `SESSION_COOKIE_SECURE=true`, `SPRING_FLYWAY_ENABLED=false`, Hikari `minimum-idle: 0` / `idle-timeout: 60000` / `keepalive-time: 0`, `spring.session.jdbc.cleanup-cron: "-"` e `management.health.db.enabled: false` para deixar o Neon dormir. Com `forward-headers-strategy: native`, confirme a faixa de proxy confiável do Render antes do deploy.

Se um terminal antigo ainda resolver `java` para JDK 17, defina `JAVA_HOME` para o Temurin 25 antes de rodar o Maven Wrapper:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\mvnw.cmd verify
```

## Estrutura do repositório

Atual:

```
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
    web/
      SpaIndexController.java
    audit/
      AuditController.java
      AuditRepository.java
      AuditService.java
      AuditSummaryView.java
    identity/
      AuthController.java
      AuthenticatedUser.java
      DuplicateHandleException.java
      IdentityRepository.java
      IdentityService.java
      InvalidCredentialsException.java
      InvalidRegistrationException.java
      RecipientNotFoundException.java
    security/
      ApiExceptionHandler.java
      RateLimitExceededException.java
      RateLimiter.java
      SecurityConfig.java
    statement/
      StatementController.java
      StatementEntryView.java
      StatementPage.java
      StatementRepository.java
      StatementService.java
    wallet/
      AccountNotFoundException.java
      IdempotencyConflictException.java
      InsufficientFundsException.java
      InvalidTransferException.java
      Money.java
      RequestHash.java
      TransferController.java
      TransferExecution.java
      TransferNotFoundException.java
      TransferReceiptView.java
      TransferResult.java
      TransferService.java
      WalletRepository.java
  src/main/resources/
    application.yaml
    db/migration/
      V1__ledger.sql
      V2__ledger_invariants.sql
      V3__spring_session.sql
      V4__seed_issuer_and_contacts.sql
  src/test/java/io/github/jmatheusmuniz/ledger/
    AuthAndAccessApiTest.java
    HealthEndpointTest.java
    LedgerPermissionsIntegrationTest.java
    LedgerSchemaIntegrationTest.java
    SpaServingAndCspTest.java
    StatementAndAuditApiTest.java
    TestcontainersConfiguration.java
    audit/
      AuditServiceTest.java
    security/
      RateLimiterTest.java
    statement/
      StatementServiceTest.java
    wallet/
      HttpConcurrencyBenchmarkTest.java
      IdempotencyIntegrationTest.java
      MoneyTest.java
      NaiveTransferIntegrationTest.java
      NaiveTransferService.java
      RequestHashTest.java
      TransferConcurrencyIntegrationTest.java
      TransferServiceTest.java
db/
  grants.sql
  reset-demo.sql
docs/
  demo.gif
  deploy.md
  design-system.svg
  decisions/
    0001-double-entry-ledger.md
    0002-ordered-row-locking.md
    0003-jdbc-client-over-jpa.md
    0004-idempotency.md
    0005-modular-monolith.md
scripts/
  generate-concurrency-report.mjs
  generate-concurrency-report.test.mjs
  parse-pg-url.mjs
  smoke-test.mjs
frontend/
  angular.json / package.json / package-lock.json / proxy.conf.json / tsconfig*.json
  public/
    brand-wordmark.svg
    ledger.svg
  src/
    index.html / main.ts / styles.scss
    app/
      app.config.ts / app.routes.ts / app.ts / app.html / app.scss / app.spec.ts
      core/
        api.models.ts / audit.service.ts / auth.guard.ts / money.ts / session.service.ts / statement.service.ts / transfer.service.ts (+ *.spec.ts)
      shared/
        entry-list.* / expired-session.ts / feedback.ts / focus-on-render.ts / receipt-details.* / signed-amount.* / surface-sheen.ts / surface-sheen.spec.ts
        landscape/
        simulation-notice/ (+ simulation-notice.spec.ts)
      pages/
        audit/ (+ audit-page.spec.ts)
        entry/ (+ entry-page.spec.ts)
        home/ (+ home-page.spec.ts)
        login/ (+ login-page.spec.ts)
        receipt/ (+ receipt-page.spec.ts)
        statement/ (+ statement-page.spec.ts)
        transfer/ (+ transfer-page.spec.ts)
.dockerignore
.env.example
.gitattributes
.gitignore
AGENTS.md
CLAUDE.md
DESIGN.md
Dockerfile
compose.yaml
LICENSE
README.md
README.pt-BR.md
SECURITY.md
render.yaml
```

## Regras do projeto

- **Idioma:** código, testes, SQL, API, ADRs, PRs e commits em **inglês**; telas em **português**; README em inglês (`README.md`) e português (`README.pt-BR.md`); documentação de trabalho (`CLAUDE.md` / `AGENTS.md`) em **português do Brasil**.
- **Privacidade:** o repositório será público. `2 - Carteira digital simulada - plano.md` fica no `.gitignore`. Nunca coloque dados pessoais, candidaturas, senhas ou segredos no código, nos docs ou nos commits.
- **Aviso de simulação:** obrigatório no rodapé de todas as telas, na tela de entrada e no topo dos READMEs. Proibido usar nome, cor ou logotipo de bancos reais ou a marca Pix. Exibir sempre `"fictícios"` junto ao saldo (ex.: `"R$ 1.000,00 fictícios"`).
- **Dinheiro em centavos:** valores monetários são sempre inteiros em centavos (`long` no Java, `bigint` no SQL). Nunca usar `double` ou `float`.
- **Fluxo por etapa:** uma etapa por vez, na ordem do plano. Ao final de cada etapa, explicar o código na ordem de leitura e fazer 3 perguntas de entrevista no chat.
- **Git / PRs:** a partir da Etapa 4, seguir o fluxo **`ponytail-task-to-pr`**: branch dedicada, commits separados (sem force push), push, PR aberto no GitHub e loop de `ponytail-review` com subagente novo e independente até zerar achados (máx. 10 rodadas), respondendo e resolvendo threads no GitHub. **O merge na `main` é sempre do dono** (nada vai direto para a `main`).
- **Design e animações:** usar **Codex `gpt-6.3-astra` (`high`)** para design de interface e animações (preferência definida pelo dono na Etapa 7); fallback aprovado pelo dono enquanto indisponível: **Claude Opus 5.6 (`high`)**.
