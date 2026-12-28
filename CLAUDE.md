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
- **Etapa 2 concluída** (PR #1 mergeado na `main` em `2bbf625`): JDBC, Flyway `12.11.0`, Testcontainers `2.0.5`, `V1__ledger.sql`, `V2__ledger_invariants.sql`, `db/grants.sql` e testes de schema/permissões (41/41 verdes).
- **Etapa 3 concluída** (28/12/2026, branch `feat/ordered-locking-transfer`, PR #2 aberto para aprovação):
  - Versão ingênua apenas em `src/test` (`NaiveTransferService` + `NaiveTransferIntegrationTest`) provando *lost update* e deadlock (500 pedidos, 20 contas, semente 42, 16 em andamento: `+R$ 6.774,22`, 20/20 contas divergentes, 24 deadlocks, 12.880 ms).
  - Transferência correta em `wallet/` (`WalletRepository`, `TransferService`, `TransferResult`, exceções de domínio) com `SELECT ... WHERE id IN (...) ORDER BY id FOR UPDATE` em `READ COMMITTED`, `TransferServiceTest` (Mockito, 6) e `TransferConcurrencyIntegrationTest` (2: 500 aleatórios + 200 opostos Ana↔Bruno — `0` divergências, `0` deadlocks, 636 ms).
  - ADR em `docs/decisions/0002-ordered-row-locking.md` com os números reais medidos em PostgreSQL 18.7.
  - `.\mvnw.cmd clean verify`: `Tests run: 50, Failures: 0, Errors: 0, Skipped: 0` (`BUILD SUCCESS`).
- **Próximo passo:** Etapa 4 — idempotência (`idempotency_key`, hash SHA-256 do pedido, replay `200 Idempotent-Replayed: true`, teste de 50 pedidos iguais simultâneos).

## Comandos

Em `backend/`:

- Windows (PowerShell): `.\mvnw.cmd verify` (exige Docker Desktop ligado por causa dos testes com Testcontainers)
- Linux/macOS: `./mvnw verify`
- Rodar só uma classe de teste: `.\mvnw.cmd test -Dtest=TransferConcurrencyIntegrationTest`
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
      InsufficientFundsException.java
      InvalidTransferException.java
      Money.java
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
      MoneyTest.java
      NaiveTransferIntegrationTest.java
      NaiveTransferService.java
      TransferConcurrencyIntegrationTest.java
      TransferServiceTest.java
db/
  grants.sql
docs/
  decisions/
    0002-ordered-row-locking.md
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

- **Idioma:** código, testes, SQL, API, ADRs e commits em **inglês**; telas em **português**; README em inglês (`README.md`) e português (`README.pt-BR.md`); documentação de trabalho (`CLAUDE.md` / `AGENTS.md`) em **português do Brasil**.
- **Privacidade:** o repositório será público. `2 - Carteira digital simulada - plano.md` fica no `.gitignore`. Nunca coloque dados pessoais, candidaturas, senhas ou segredos no código, nos docs ou nos commits.
- **Aviso de simulação:** obrigatório no rodapé de todas as telas, na tela de entrada e no topo dos READMEs. Proibido usar nome, cor ou logotipo de bancos reais ou a marca Pix. Exibir sempre `"fictícios"` junto ao saldo (ex.: `"R$ 1.000,00 fictícios"`).
- **Dinheiro em centavos:** valores monetários são sempre inteiros em centavos (`long` no Java, `bigint` no SQL). Nunca usar `double` ou `float`.
- **Fluxo por etapa:** uma etapa por vez, na ordem do plano. Ao final de cada etapa, explicar o código na ordem de leitura e fazer 3 perguntas de entrevista no chat.
- **Git:** a partir da Etapa 2, criar branch dedicada, commits separados, push da branch e PR aberto para aprovação. **O merge na `main` é sempre do dono** (nada vai direto para a `main`).
