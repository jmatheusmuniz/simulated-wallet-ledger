# CLAUDE.md

`AGENTS.md` é uma cópia exata deste arquivo, para Codex e Antigravity. Mudou um, copie para o outro.

## O que é

**`simulated-wallet-ledger`** — carteira digital simulada com livro contábil de partidas dobradas, contas fictícias, transferências idempotentes, extrato paginado e página pública de auditoria.

Todo o dinheiro é 100% fictício. O projeto não é banco nem instituição de pagamento e não tem relação com nenhuma empresa.

O plano local está em `2 - Carteira digital simulada - plano.md` (ignorado pelo Git).
Repositório no GitHub: `https://github.com/jmatheusmuniz/simulated-wallet-ledger` (privado por enquanto).

## Stack

- **Java 25** (Eclipse Temurin)
- **Spring Boot 4.2.1** (starters modulares: `webmvc`, `actuator`, `jdbc`, `flyway` e respectivos `*-test`)
- **SQL explícito com `JdbcClient`** (sem JPA/Hibernate)
- **PostgreSQL 18** (`postgres:18-alpine`, `PostgreSQL 18.7`) + **Flyway 12.11.0** (`flyway-database-postgresql`)
- **Testcontainers 2.0.5** (`testcontainers-junit-jupiter`, `testcontainers-postgresql`, import `org.testcontainers.postgresql.PostgreSQLContainer` com `@ServiceConnection`)
- **Angular 22** + **Angular Material** + **Vitest** (Etapas 7 e 8)
- **Maven Wrapper** (`./mvnw` / `mvnw.cmd`, Maven 3.9.16, `only-script`)
- **JUnit Jupiter 6.1.3** + **Mockito** + **MockMvc**
- **Docker** / Docker Compose + **GitHub Actions** (build Maven + Gitleaks)

## Estado atual

- **Etapa 0 concluída** (`f4da1bb`, `487420d`, `dd30f57` na `main`): JDK 25 (Temurin), Maven Wrapper (`only-script`, Maven 3.9.16), tipo `Money` em centavos e `MoneyTest`.
- **Etapa 1 concluída** (`39331a5`, `96a62e5`, `ccd283d` na `main`, CI `52407392116` verde em 39 s): Spring Boot 4.2.1 mínimo, `/actuator/health`, `compose.yaml` (Postgres 18), `.gitattributes` e `.github/workflows/ci.yml`.
- **Etapa 2 concluída** (PR #1 mergeado em `2bbf625`): JDBC, Flyway `12.11.0`, Testcontainers `2.0.5`, `V1__ledger.sql`, `V2__ledger_invariants.sql`, `db/grants.sql` e testes de schema/permissões (41/41 verdes).
- **Etapa 3 concluída** (PR #2 mergeado em `83c5c37`): transferência ingênua (`+R$ 6.774,22`, 24 deadlocks, 20/20 divergentes, 12.880 ms) vs `FOR UPDATE` em ordem de `id` (`R$ 0,00`, 0 deadlocks, 0 divergentes, 636 ms) e ADR `docs/decisions/0002-ordered-row-locking.md` (50/50 verdes).
- **Etapa 4 concluída** (28/12/2026, PR #3 mergeado em `ac9429f` + PR #4 de follow-up em `feat/idempotency` com ajustes do `ponytail-review`):
  - `RequestHash` (SHA-256 canônico `v1`), `IdempotencyConflictException`, `TransferExecution` e métodos de `idempotency_key` + reconstrução do comprovante no `WalletRepository`.
  - Sobrecarga idempotente no `TransferService` (`INSERT ... ON CONFLICT DO NOTHING` antes dos locks de conta, checagem de dono da conta origem, replay `replayed = true`, conflito de payload e rollback da chave em falha como saldo insuficiente).
  - `RequestHashTest`, testes unitários atualizados em `TransferServiceTest`, `IdempotencyIntegrationTest` (50 pedidos iguais simultâneos, conflito de payload, isolamento entre usuários, rollback/retry após saldo insuficiente) e ADR `docs/decisions/0004-idempotency.md`.
- **Próximo passo:** Etapa 5 — usuários, sessão (Spring Session JDBC), Spring Security (cookies `HttpOnly`/`Secure`/`SameSite=Lax`, CSRF `spa()`), endpoints `/api/demo-sessions`, `/api/users`, `/api/session` e teste bloqueando acesso ao comprovante de outro usuário.

## Comandos

Em `backend/`:

- Windows (PowerShell): `.\mvnw.cmd verify` (exige Docker Desktop ligado por causa dos testes com Testcontainers)
- Linux/macOS: `./mvnw verify`
- Rodar só uma classe de teste: `.\mvnw.cmd test -Dtest=IdempotencyIntegrationTest`
- Subir a API localmente (com `docker compose up -d` antes): `.\mvnw.cmd spring-boot:run`

Na raiz (PostgreSQL 18 local):

- Subir banco: `docker compose up -d --wait`
- Parar banco: `docker compose down`
- Validar config: `docker compose config`
- **Nota Postgres 18:** o volume da imagem oficial `postgres:18` deve ser montado em `/var/lib/postgresql` (não `/var/lib/postgresql/data`).
- **Nota Testcontainers 2.0:** use `testcontainers-postgresql` e `org.testcontainers.postgresql.PostgreSQLContainer` (sem genérico `<?>`).

Se um terminal antigo ainda resolver `java` para JDK 17, defina `JAVA_HOME` para o Temurin 25 antes de rodar o Maven Wrapper:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\mvnw.cmd verify
```

## Estrutura do repositório

Atual:

```
.github/workflows/ci.yml
backend/
  .mvn/wrapper/maven-wrapper.properties
  mvnw / mvnw.cmd / mvnwDebug / mvnwDebug.cmd
  pom.xml
  src/main/java/io/github/jmatheusmuniz/ledger/
    SimulatedWalletLedgerApplication.java
    wallet/
      AccountNotFoundException.java
      IdempotencyConflictException.java
      InsufficientFundsException.java
      InvalidTransferException.java
      Money.java
      RequestHash.java
      TransferExecution.java
      TransferResult.java
      TransferService.java
      WalletRepository.java
  src/main/resources/
    application.yaml
    db/migration/
      V1__ledger.sql
      V2__ledger_invariants.sql
  src/test/java/io/github/jmatheusmuniz/ledger/
    HealthEndpointTest.java
    LedgerPermissionsIntegrationTest.java
    LedgerSchemaIntegrationTest.java
    TestcontainersConfiguration.java
    wallet/
      IdempotencyIntegrationTest.java
      MoneyTest.java
      NaiveTransferIntegrationTest.java
      NaiveTransferService.java
      RequestHashTest.java
      TransferConcurrencyIntegrationTest.java
      TransferServiceTest.java
db/
  grants.sql
docs/
  decisions/
    0002-ordered-row-locking.md
    0004-idempotency.md
.env.example
.gitattributes
.gitignore
AGENTS.md
CLAUDE.md
compose.yaml
LICENSE
```

Prevista nas próximas etapas:

```
backend/       Spring Boot (identity, wallet, statement, audit)
frontend/      Angular 22 + Angular Material + Vitest
db/            permissões e carga inicial
docs/          decisões técnicas (docs/decisions/) e diagramas
Dockerfile
README.md
README.pt-BR.md
SECURITY.md
```

## Regras do projeto

- **Idioma:** código, testes, SQL, API, ADRs, PRs e commits em **inglês**; telas em **português**; README em inglês (`README.md`) e português (`README.pt-BR.md`); documentação de trabalho (`CLAUDE.md` / `AGENTS.md`) em **português do Brasil**.
- **Privacidade:** o repositório será público. `2 - Carteira digital simulada - plano.md` fica no `.gitignore`. Nunca coloque dados pessoais, candidaturas, senhas ou segredos no código, nos docs ou nos commits.
- **Aviso de simulação:** obrigatório no rodapé de todas as telas, na tela de entrada e no topo dos READMEs. Proibido usar nome, cor ou logotipo de bancos reais ou a marca Pix. Exibir sempre `"fictícios"` junto ao saldo (ex.: `"R$ 1.000,00 fictícios"`).
- **Dinheiro em centavos:** valores monetários são sempre inteiros em centavos (`long` no Java, `bigint` no SQL). Nunca usar `double` ou `float`.
- **Fluxo por etapa:** uma etapa por vez, na ordem do plano. Ao final de cada etapa, explicar o código na ordem de leitura e fazer 3 perguntas de entrevista no chat.
- **Git / PRs:** a partir da Etapa 4, seguir o fluxo **`ponytail-task-to-pr`**: branch dedicada, commits separados (sem force push), push, PR aberto no GitHub e loop de `ponytail-review` com subagente novo e independente até zerar achados (máx. 10 rodadas), respondendo e resolvendo threads no GitHub. **O merge na `main` é sempre do dono** (nada vai direto para a `main`).
