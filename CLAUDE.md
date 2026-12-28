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
- **JUnit Jupiter 6.1.3** + **MockMvc**
- **Docker** / Docker Compose + **GitHub Actions** (build Maven + Gitleaks)

## Estado atual

- **Etapa 0 concluída** (`f4da1bb`, `487420d`, `dd30f57` na `main`): JDK 25 (Temurin), Maven Wrapper (`only-script`, Maven 3.9.16), tipo `Money` em centavos e `MoneyTest`.
- **Etapa 1 concluída** (`39331a5`, `96a62e5`, `ccd283d` na `main`, CI `52407392116` verde em 39 s): Spring Boot 4.2.1 mínimo, `/actuator/health`, `compose.yaml` (Postgres 18), `.gitattributes` e `.github/workflows/ci.yml`.
- **Etapa 2 concluída** (28/12/2026, branch `feat/ledger-schema`, PR aberto para aprovação):
  - Dependências JDBC, Flyway `12.11.0` (`flyway-database-postgresql`), driver PostgreSQL `42.7.15` e Testcontainers `2.0.5` em `backend/pom.xml`; datasource/Hikari (`maximum-pool-size: 5`, `minimum-idle: 0`) em `application.yaml`.
  - Migrações Flyway: `V1__ledger.sql` (6 tabelas, constraints e índices) e `V2__ledger_invariants.sql` (funções PL/pgSQL e gatilhos `append-only` + `check_double_entry` `deferrable initially deferred`).
  - Permissões mínimas da role de runtime em `db/grants.sql` (`wallet_app`).
  - Testes reais contra `postgres:18-alpine` via `TestcontainersConfiguration` (`@ServiceConnection`): `HealthEndpointTest` (2), `LedgerSchemaIntegrationTest` (17), `LedgerPermissionsIntegrationTest` (2) e `MoneyTest` (20) — total `Tests run: 41, Failures: 0, Errors: 0, Skipped: 0` (`BUILD SUCCESS`).
  - `compose.yaml` validado em execução real (`PostgreSQL 18.7` subiu `healthy` em 6 s em `127.0.0.1:5432` e foi desmontado com `down -v`).
- **Próximo passo:** Etapa 3 — transferência ingênua nos testes (mostrando saldo errado) versus transferência com bloqueio `FOR UPDATE` em ordem de `id`, mais decisão em `docs/decisions/`.

## Comandos

Em `backend/`:

- Windows (PowerShell): `.\mvnw.cmd verify` (exige Docker Desktop ligado por causa dos testes com Testcontainers)
- Linux/macOS: `./mvnw verify`
- Rodar só uma classe de teste: `.\mvnw.cmd test -Dtest=LedgerSchemaIntegrationTest`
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
    wallet/Money.java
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
    wallet/MoneyTest.java
db/
  grants.sql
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

- **Idioma:** código, testes, SQL, API e commits em **inglês**; telas em **português**; README em inglês (`README.md`) e português (`README.pt-BR.md`); documentação de trabalho (`CLAUDE.md` / `AGENTS.md`) em **português do Brasil**.
- **Privacidade:** o repositório será público. `2 - Carteira digital simulada - plano.md` fica no `.gitignore`. Nunca coloque dados pessoais, candidaturas, senhas ou segredos no código, nos docs ou nos commits.
- **Aviso de simulação:** obrigatório no rodapé de todas as telas, na tela de entrada e no topo dos READMEs. Proibido usar nome, cor ou logotipo de bancos reais ou a marca Pix. Exibir sempre `"fictícios"` junto ao saldo (ex.: `"R$ 1.000,00 fictícios"`).
- **Dinheiro em centavos:** valores monetários são sempre inteiros em centavos (`long` no Java, `bigint` no SQL). Nunca usar `double` ou `float`.
- **Fluxo por etapa:** uma etapa por vez, na ordem do plano. Ao final de cada etapa, explicar o código na ordem de leitura e fazer 3 perguntas de entrevista no chat.
- **Git:** a partir da Etapa 2, criar branch dedicada, commits separados, push da branch e PR aberto para aprovação. **O merge na `main` é sempre do dono** (nada vai direto para a `main`).
