# CLAUDE.md

`AGENTS.md` é uma cópia exata deste arquivo, para Codex e Antigravity. Mudou um, copie para o outro.

## O que é

**`simulated-wallet-ledger`** — carteira digital simulada com livro contábil de partidas dobradas, contas fictícias, transferências idempotentes, extrato paginado e página pública de auditoria.

Todo o dinheiro é 100% fictício. O projeto não é banco nem instituição de pagamento e não tem relação com nenhuma empresa.

O plano local está em `2 - Carteira digital simulada - plano.md` (ignorado pelo Git).
Repositório no GitHub: `https://github.com/jmatheusmuniz/simulated-wallet-ledger` (privado por enquanto).

## Stack

- **Java 25** (Eclipse Temurin)
- **Spring Boot 4.2.1** (starters modulares: `webmvc`, `actuator` e respectivos `*-test`)
- **SQL explícito com `JdbcClient`** (sem JPA/Hibernate; a partir da Etapa 2)
- **PostgreSQL 18** (`postgres:18-alpine` no `compose.yaml`) + **Flyway** (Etapa 2)
- **Angular 22** + **Angular Material** + **Vitest** (Etapas 7 e 8)
- **Maven Wrapper** (`./mvnw` / `mvnw.cmd`, Maven 3.9.16, `only-script`)
- **JUnit Jupiter 6.1.3** + **MockMvc** (depois Testcontainers)
- **Docker** / Docker Compose + **GitHub Actions** (build Maven + Gitleaks)

## Estado atual

- **Etapa 0 concluída** (28/12/2026): JDK 25 (Temurin), Maven Wrapper (`only-script`, Maven 3.9.16), tipo `Money` em centavos e `MoneyTest`.
- **Etapa 1 concluída** (28/12/2026):
  - `backend/pom.xml` migrado para `spring-boot-starter-parent:4.2.1` com `spring-boot-starter-webmvc`, `spring-boot-starter-actuator`, `spring-boot-starter-webmvc-test` e `spring-boot-starter-actuator-test`.
  - Aplicação mínima (`SimulatedWalletLedgerApplication`), `application.yaml` expondo somente `/actuator/health` (`show-details: never`) e `HealthEndpointTest` (usando `@AutoConfigureMockMvc` de `org.springframework.boot.webmvc.test.autoconfigure`).
  - `.\mvnw.cmd clean verify` verde (`Tests run: 22`, JAR executável gerado) e smoke test HTTP real em `/actuator/health` (`200 {"groups":["liveness","readiness"],"status":"UP"}`) e `/actuator/env` (`404`).
  - `compose.yaml` com `postgres:18-alpine` (volume em `/var/lib/postgresql`, bind `127.0.0.1`), `.env.example`, `.gitattributes` (`mvnw` sempre LF) e `.github/workflows/ci.yml` (actions pinadas por SHA + Gitleaks). Sintaxe de `compose.yaml` validada com `docker compose config`; container ainda não subido porque o Docker Desktop estava desligado.
- **Próximo passo:** Etapa 2 — `V1__ledger.sql`, Flyway, `JdbcClient`, permissões restritas (`wallet_app`) e testes de invariantes com Testcontainers.

## Comandos

Em `backend/`:

- Windows (PowerShell): `.\mvnw.cmd verify` (ou `.\mvnw.cmd test`)
- Linux/macOS: `./mvnw verify` (ou `./mvnw test`)
- Rodar só uma classe de teste: `.\mvnw.cmd test -Dtest=MoneyTest`
- Subir a API localmente: `.\mvnw.cmd spring-boot:run`

Na raiz (PostgreSQL 18 local):

- Subir banco: `docker compose up -d`
- Parar banco: `docker compose down`
- Validar config: `docker compose config`
- **Nota Postgres 18:** o volume da imagem oficial `postgres:18` deve ser montado em `/var/lib/postgresql` (não `/var/lib/postgresql/data`).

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
  src/main/resources/application.yaml
  src/test/java/io/github/jmatheusmuniz/ledger/
    HealthEndpointTest.java
    wallet/MoneyTest.java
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
db/            migrações, permissões e carga inicial
docs/          decisões técnicas (docs/decisions/) e diagramas
Dockerfile
README.md
README.pt-BR.md
SECURITY.md
```

## Regras do projeto

- **Idioma:** código, testes, API e commits em **inglês**; telas em **português**; README em inglês (`README.md`) e português (`README.pt-BR.md`); documentação de trabalho (`CLAUDE.md` / `AGENTS.md`) em **português do Brasil**.
- **Privacidade:** o repositório será público. `2 - Carteira digital simulada - plano.md` fica no `.gitignore`. Nunca coloque dados pessoais, candidaturas, senhas ou segredos no código, nos docs ou nos commits.
- **Aviso de simulação:** obrigatório no rodapé de todas as telas, na tela de entrada e no topo dos READMEs. Proibido usar nome, cor ou logotipo de bancos reais ou a marca Pix. Exibir sempre `"fictícios"` junto ao saldo (ex.: `"R$ 1.000,00 fictícios"`).
- **Dinheiro em centavos:** valores monetários são sempre inteiros em centavos (`long` no Java, `bigint` no SQL). Nunca usar `double` ou `float`.
- **Fluxo por etapa:** uma etapa por vez, na ordem do plano. Ao final de cada etapa, explicar o código na ordem de leitura e fazer 3 perguntas de entrevista no chat.
- **Git:** nenhum commit, branch, push, PR ou merge sem pedido explícito do dono.
