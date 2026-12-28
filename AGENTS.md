# CLAUDE.md

`AGENTS.md` é uma cópia exata deste arquivo, para Codex e Antigravity. Mudou um, copie para o outro.

## O que é

**`simulated-wallet-ledger`** — carteira digital simulada com livro contábil de partidas dobradas, contas fictícias, transferências idempotentes, extrato paginado e página pública de auditoria.

Todo o dinheiro é 100% fictício. O projeto não é banco nem instituição de pagamento e não tem relação com nenhuma empresa.

O plano local está em `2 - Carteira digital simulada - plano.md` (ignorado pelo Git).

## Stack

- **Java 25** (Eclipse Temurin)
- **Spring Boot 4.2.1** (a partir da Etapa 1)
- **SQL explícito com `JdbcClient`** (sem JPA/Hibernate)
- **PostgreSQL 18** + **Flyway**
- **Angular 22** + **Angular Material** + **Vitest** (Etapas 7 e 8)
- **Maven Wrapper** (`./mvnw` / `mvnw.cmd`, Maven 3.9.16, `only-script`)
- **JUnit Jupiter 6.1.3** (Etapa 0; depois Testcontainers e MockMvc)
- **Docker** / Docker Compose

## Estado atual

- **Etapa 0 concluída** (28/12/2026):
  - JDK 25 (Temurin) instalado.
  - Projeto Maven criado em `backend/` com Maven Wrapper (`only-script`, Maven 3.9.16).
  - Tipo de valor `Money` em centavos (`io.github.jmatheusmuniz.ledger.wallet.Money`) e testes unitários JUnit Jupiter (`MoneyTest`).
  - Arquivos base da raiz: `.gitignore`, `LICENSE`, `CLAUDE.md`, `AGENTS.md`.
- **Próximo passo:** Etapa 1 — Spring Boot 4.2.1 mínimo (`/actuator/health`), Docker Compose com PostgreSQL 18 e CI no GitHub Actions.

## Comandos

Em `backend/`:

- Windows (PowerShell): `.\mvnw.cmd test`
- Linux/macOS: `./mvnw test`
- Rodar só uma classe de teste: `.\mvnw.cmd test -Dtest=MoneyTest`
- Limpar e testar: `.\mvnw.cmd clean test`

Se o comando `java` padrão do Windows ainda resolver para JDK 17 (por causa de `C:\Program Files\Common Files\Oracle\Java\javapath` no `PATH`), defina `JAVA_HOME` para o diretório do Temurin 25 antes de rodar o Maven Wrapper:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25...'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\mvnw.cmd test
```

## Estrutura do repositório

Atual:

```
backend/
  .mvn/wrapper/maven-wrapper.properties
  mvnw / mvnw.cmd
  pom.xml
  src/main/java/io/github/jmatheusmuniz/ledger/wallet/Money.java
  src/test/java/io/github/jmatheusmuniz/ledger/wallet/MoneyTest.java
.gitignore
AGENTS.md
CLAUDE.md
LICENSE
```

Prevista nas próximas etapas:

```
backend/       Spring Boot (identity, wallet, statement, audit)
frontend/      Angular 22 + Angular Material + Vitest
db/            migrações, permissões e carga inicial
docs/          decisões técnicas (docs/decisions/) e diagramas
.github/       workflows de CI/CD, Dependabot e modelo de PR
Dockerfile
compose.yaml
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
