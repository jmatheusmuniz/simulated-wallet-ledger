# Simulated Wallet Ledger

Projeto de estudo de uma carteira digital com livro contábil de partidas dobradas e dinheiro fictício, feito para provar que os saldos continuam corretos quando milhares de transferências HTTP chegam ao mesmo tempo.

[Read in English](README.md)

> **Aviso de simulação:** Este projeto usa dinheiro 100% fictício para estudo. Não é banco nem instituição de pagamento, não tem ligação com nenhuma empresa e não movimenta dinheiro real. Não informe dados pessoais nem reutilize senhas reais.

## Demo e relatório de concorrência

- **Demo no ar:** [simulated-wallet-ledger.onrender.com](https://simulated-wallet-ledger.onrender.com) (plano gratuito do Render dorme após cerca de 15 minutos sem uso; acordar leva cerca de 30 a 60 segundos, e com o servidor acordado a resposta levou 795 ms na última checagem; os dados são reiniciados toda semana)
- **Relatório público de concorrência:** [jmatheusmuniz.github.io/simulated-wallet-ledger](https://jmatheusmuniz.github.io/simulated-wallet-ledger/) (HTML estático gerado a partir da última rodada de 10.000 transferências na `main`; também salvo como artefato `concurrency-report-10k` no GitHub Actions)

![Fluxo de transferência e auditoria pública com soma zero](docs/demo.gif)

## O problema

No nível padrão `READ COMMITTED` do PostgreSQL, atualizar o saldo sem bloqueio perde gravações quando transferências concorrentes leem o mesmo valor inicial. Bloquear duas contas fora de ordem (`A` antes de `B` contra `B` antes de `A`) causa deadlocks (`40P01`). E reenviar uma requisição HTTP após timeout move dinheiro duas vezes se o servidor não guardar uma chave de idempotência.

## O resultado

Medido pelo workflow [`pages.yml`](.github/workflows/pages.yml) no GitHub Actions no commit [`1170088`](https://github.com/jmatheusmuniz/simulated-wallet-ledger/commit/1170088f6d23303d59fa3c4eb7c25401796caa2d) (execução `52742122732`, `ubuntu-latest` com 2 CPUs, Java `25.0.5.1`, PostgreSQL `18.7`, semente `42`, 20 contas de clientes com `R$ 1.000,00` fictícios cada).

| Métrica | Ingênua (sem bloqueio, banco direto) | Bloqueio em ordem + Idempotência (HTTP) |
| --- | ---: | ---: |
| Pedidos enviados | 500 | 11.000 (10.000 únicas + 1.000 repetições) |
| Teto em andamento | 16 | 200 |
| Concluídas | 494 | 9.236 (`201`) |
| Repetidas barradas | 0 | 940 (`200`, `Idempotent-Replayed: true`) |
| Sem saldo | 2 | 824 (`422`) |
| Deadlocks (`40P01`) | 4 | 0 |
| Erros inesperados | 0 | 0 |
| Total final dos clientes | `R$ 25.069,18` | `R$ 20.000,00` |
| Diferença para `R$ 20.000,00` | **`+ R$ 5.069,18`** | **`R$ 0,00`** |
| Soma geral (com `ISSUER`) | `+ R$ 5.069,18` | `R$ 0,00` |
| Contas divergentes | 20 / 20 | 0 / 20 |
| Tempo total | 3,4 s | 58,9 s (`186,75 req/s`) |
| Latência HTTP (`p50` / `p95` / `p99` / `máx`) | — | `961,3` / `2.290,9` / `3.080,2` / `5.090,2 ms` |
| Invariantes aprovadas | Reprovou | 8 / 8 |

A versão ingênua chama o banco direto com 500 pedidos como contraexemplo, então o tempo dela não é diretamente comparável à rodada HTTP completa (que passa por Spring Security, sessão JDBC, CSRF e `Idempotency-Key`).

## Como uma transferência funciona

Cada transferência roda numa única transação PostgreSQL em `READ COMMITTED`. O servidor reserva a chave de idempotência antes de travar linhas e bloqueia as duas contas em ordem crescente de `id` para evitar deadlocks entre envios opostos.

```mermaid
sequenceDiagram
    participant C as Cliente Angular
    participant A as API Spring Boot
    participant DB as PostgreSQL 18

    C->>A: POST /api/transfers (Cookie, X-XSRF-TOKEN, Idempotency-Key)
    A->>DB: BEGIN (READ COMMITTED)
    A->>DB: INSERT idempotency_key (user_id, key, request_hash) ON CONFLICT DO NOTHING
    alt Chave já existe
        DB-->>A: 0 linhas (espera se a primeira tx ainda está rodando)
        A->>DB: SELECT request_hash e comprovante salvos
        alt Hash diferente
            A-->>C: 422 Conflito de idempotência
        else Hash igual
            A-->>C: 200 Comprovante (Idempotent-Replayed: true)
        end
    else Nova chave reservada
        DB-->>A: 1 linha
        A->>DB: SELECT id, kind, balance_cents FROM account WHERE id IN (a, b) ORDER BY id FOR UPDATE
        A->>A: Valida titularidade, tipo das contas e saldo suficiente
        A->>DB: UPDATE account SET balance_cents = balance_cents + delta RETURNING balance_cents
        A->>DB: INSERT ledger_transaction + 2 linhas em ledger_entry (-valor, +valor)
        A->>DB: UPDATE idempotency_key SET transaction_id = tx.id
        A->>DB: COMMIT (gatilho adiado confere SUM(amount_cents) = 0)
        A-->>C: 201 Comprovante
    end
```

## Decisões de design

Cada decisão tem uma página curta em `docs/decisions/` com o que foi escolhido e o que foi descartado:

- [ADR 0001: Livro contábil de partidas dobradas e imutável](docs/decisions/0001-double-entry-ledger.md) (em vez de coluna mutável de saldo ou soma do histórico a cada leitura)
- [ADR 0002: Bloqueio pessimista em ordem](docs/decisions/0002-ordered-row-locking.md) (em vez de `FOR UPDATE` sem ordem ou laços de retry com `SERIALIZABLE`)
- [ADR 0003: SQL explícito com `JdbcClient`](docs/decisions/0003-jdbc-client-over-jpa.md) (em vez de JPA/Hibernate ou jOOQ)
- [ADR 0004: Chaves de idempotência no banco](docs/decisions/0004-idempotency.md) (em vez de lock em Redis ou retorno HTTP `409` em repetições simultâneas)
- [ADR 0005: Monólito modular num único serviço](docs/decisions/0005-modular-monolith.md) (em vez de microsserviços ou hospedagem separada para front e back)

Outros documentos: [DESIGN.md](DESIGN.md) detalha os tokens Terafox, os SVGs e as animações Apache-2.0 adaptadas do BamboUI; [docs/deploy.md](docs/deploy.md) documenta o deploy em Neon, Render e GitHub Actions.

## Como rodar localmente

Requisitos: Docker (com Compose v2).

```bash
docker compose up -d --build --wait
```

Abra `http://localhost:8080`. A stack sobe o PostgreSQL 18, aplica as migrações Flyway `V1` a `V4`, serve o build do Angular 22 com nonce de CSP por requisição e cria três contatos fictícios (`ana`, `bruno`, `carla`).

Para parar e apagar o volume local:

```bash
docker compose down -v
```

Para rodar backend e frontend em desenvolvimento:

```bash
docker compose up -d --wait postgres
# Em backend/ (exige Java 25)
./mvnw spring-boot:run
# Em frontend/ (exige Node 24)
npm ci && npm start
```

Depois abra `http://localhost:4200` (o servidor de desenvolvimento do Angular encaminha `/api` e `/actuator` para `http://127.0.0.1:8080`).

No Windows PowerShell, use `.\mvnw.cmd` no lugar de `./mvnw`.

## Como repetir o teste de concorrência

Com o Docker ligado (o Testcontainers sobe um PostgreSQL 18 limpo):

```bash
cd backend
./mvnw --batch-mode test \
  -Dtest.excludedGroups= \
  -Dgroups=benchmark \
  -Dtest=HttpConcurrencyBenchmarkTest \
  -Dbenchmark.transfers=10000 \
  -Dbenchmark.maxInFlight=200 \
  -Dbenchmark.output=../reports/concurrency/report.json
```

Para gerar o relatório HTML estático na raiz do repositório:

```bash
node --test scripts/generate-concurrency-report.test.mjs
node scripts/generate-concurrency-report.mjs reports/concurrency/report.json reports/concurrency/site
```

Abra `reports/concurrency/site/index.html` no navegador. A página não usa scripts externos, fontes externas nem CDN.

## Segurança e privacidade

As sessões ficam no PostgreSQL (`WALLET_SESSION`, `HttpOnly`, `SameSite=Lax`, `Secure` atrás de HTTPS). Requisições que alteram estado exigem token CSRF SPA do Spring Security, rotacionado em login, cadastro e logout. O `SpaIndexController` gera um nonce aleatório de 16 bytes por requisição em `<app-root ngCspNonce="...">`, permitindo `style-src 'self' 'nonce-<X>'` sem `'unsafe-inline'`. Em produção a aplicação conecta com o papel restrito `wallet_app` (`db/grants.sql`), e gatilhos no banco bloqueiam `UPDATE` e `DELETE` nas tabelas contábeis. O Gitleaks roda em todo push e pull request.

Veja [SECURITY.md](SECURITY.md) para relato privado de vulnerabilidades e detalhes do escopo.

## Limites conhecidos e próximos passos

- **Disputa em conta quente:** transferências simultâneas envolvendo a mesma conta esperam na trava daquela linha. Para milhares de envios por segundo numa única conta, seria preciso usar subcontas particionadas ou liquidação assíncrona.
- **Rate limit em memória por instância:** o `RateLimiter` atende bem um único contêiner gratuito, mas com várias instâncias precisaria de um armazenamento compartilhado ou limite na borda.
- **Retenção de chaves de idempotência:** a limpeza semanal apaga `idempotency_key` junto com os dados da demo. Em produção, seria preciso um TTL explícito maior que a janela de retry dos clientes.
- **Cold start no plano gratuito:** o Render hiberna após cerca de 15 minutos ocioso, levando de 30 a 60 segundos para responder no primeiro acesso.
- **Próximos passos:** testar rate limit distribuído e adicionar expiração explícita por TTL para `idempotency_key`.

## O que aprendi

- **Reservar a chave de idempotência antes das travas simplifica falhas.** O `INSERT ... ON CONFLICT DO NOTHING` dentro da mesma transação faz o próprio PostgreSQL serializar requisições duplicadas; se a transferência falhar (por exemplo, sem saldo), o rollback remove a chave e permite nova tentativa segura.
- **Contar deadlocks pelo corpo HTTP 500 falha em silêncio.** O Spring Boot omite mensagens de exceção no corpo 500 por padrão, então procurar `"40P01"` sempre retornava `0`. Passar a ler `pg_stat_database.deadlocks` expôs outro detalhe: no PostgreSQL 18 as estatísticas pendentes ficam em memória na conexão por 1 a 10 segundos até fechar (`softEvictConnections()`) e exigir `pg_stat_clear_snapshot()` a cada iteração do poll.
- **CSP estrita com Angular exige alinhar build e servidor.** Desligar `inlineCritical` tirou os estilos inline do HTML gerado, e o `SpaIndexController` injeta `ngCspNonce` aleatório a cada resposta para que os estilos em runtime rodem sem `'unsafe-inline'`. Efeitos dinâmicos de mouse (`appSurfaceSheen` e paralaxe da paisagem) atualizam variáveis CSS via CSSOM, sem atributos `style=` inline.
- **Saldo guardado e livro imutável funcionam bem juntos quando existe conciliação.** Manter `balance_cents` e `balance_after_cents` deixa transferências e paginação por cursor rápidas, enquanto `GET /api/audit/summary` roda uma conciliação em `LEFT JOIN` único sob `REPEATABLE READ` para acusar qualquer divergência.
- **Semente fixa e contraexemplo tornam o teste honesto.** Rodar a versão ingênua junto com 11.000 requisições HTTP reais (200 *virtual threads* em andamento) mostra saldo inventado e deadlocks a cada execução do CI.

## Licença

[MIT](LICENSE)
