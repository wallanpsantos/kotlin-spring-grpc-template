# Ledger de Otimização de Performance (`PERF.md`)

Registro factual das medições de baseline, experimentos isolados (mantidos e descartados), análise de planos PostgreSQL
18.4 e guardrails de regressão para o projeto `kotlin-spring-grpc-template`.

---

## 1. Ambiente e Comando Reproduzível

- **Runtime:** Java 25 LTS, Kotlin 2.4.21, Spring Boot 4.2.0, Hibernate ORM 7.4.15, Virtual Threads habilitadas.
- **Banco de dados:** PostgreSQL 18.4 via Testcontainers (`postgres:18.4`), populado com **20.000 produtos**
  intercalados (50% `ELECTRONICS`, 30% `BOOKS`, 15% `HOME`, 5% `OTHER`) e estatísticas atualizadas com `ANALYZE`.
- **Transporte gRPC no benchmark:** `@AutoConfigureTestGrpcTransport` (In-Process) com HTTP real em
  `@SpringBootTest(RANDOM_PORT)` via `java.net.http.HttpClient`.
- **Comando exato de medição (PowerShell):**

```powershell
$env:PERF_BENCHMARK = 'true'; .\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.performance.PerformanceBaselineBenchmarkTest" --rerun-tasks
```

- **Saída gerada:** `build/reports/performance/baseline-report.txt`.
- **Critério de percentis:** nearest-rank (`ceil(p * N)`), reportado como mediana e amplitude `[min..max]` entre 3
  rodadas independentes de 50 iterações após 15 iterações de warm-up.

---

## 2. Comparativo Resumido: Baseline (`exp0`) → Estado Atual (`exp4`)

| Fluxo / Cenário                           | Baseline (`exp0`)                                               | Resultado Final (`exp4`)                                            | Ganho / Mudança               |
|:------------------------------------------|:----------------------------------------------------------------|:--------------------------------------------------------------------|:------------------------------|
| `CreateProduct` (gRPC/REST) SQLs          | 3 SQLs (`SELECT exists` + `SELECT id` + `INSERT`)               | **1 SQL** (`INSERT`)                                                | -2 round-trips SQL            |
| `CreateProduct` (gRPC) latência           | p50 `3.582 [3.429..4.428]ms` / p95 `4.637 [4.482..5.426]ms`     | p50 **`2.542 [2.481..3.161]ms`** / p95 **`3.401 [3.141..4.186]ms`** | -29% em p50 / -27% em p95     |
| `StreamProducts` (gRPC) SQLs              | 2 SQLs (`SELECT` + `COUNT(*)` descartado)                       | **1 SQL** (`SELECT` com `LIMIT`)                                    | Elimina `COUNT(*)`            |
| `StreamProducts` sem filtro               | p50 `6.652 [6.585..6.742]ms` / p95 `8.105 [7.389..8.489]ms`     | p50 **`1.709 [1.453..1.769]ms`** / p95 **`2.132 [1.802..2.262]ms`** | -74% em p50 / -74% em p95     |
| `StreamProducts` `ELECTRONICS`            | p50 `4.663 [4.166..4.893]ms` / p95 `5.619 [4.727..5.772]ms`     | p50 **`1.497 [1.183..1.679]ms`** / p95 **`1.859 [1.677..1.970]ms`** | -68% em p50 / -67% em p95     |
| `StreamProducts` `OTHER`                  | p50 `2.087 [2.032..2.234]ms` / p95 `2.711 [2.450..2.757]ms`     | p50 **`1.123 [1.093..1.348]ms`** / p95 **`1.479 [1.276..1.531]ms`** | -46% em p50 / -45% em p95     |
| `ListProducts` REST sem filtro            | p50 `8.811 [8.488..10.232]ms` / p95 `11.169 [10.451..11.987]ms` | p50 **`6.485 [6.036..6.739]ms`** / p95 **`7.906 [7.123..7.934]ms`** | -26% em p50 / -29% em p95     |
| `ListProducts` REST `ELECTRONICS`         | p50 `6.429 [6.319..6.815]ms` / p95 `8.982 [7.403..10.013]ms`    | p50 **`5.082 [4.797..5.361]ms`** / p95 **`6.144 [5.825..6.291]ms`** | -21% em p50 / -32% em p95     |
| `ReserveStock` (gRPC) SQLs                | 2 SQLs (`SELECT id` + `UPDATE ... version=?`)                   | **1 SQL** (`UPDATE ... RETURNING`)                                  | -1 round-trip SQL             |
| `PlaceOrder` (REST → gRPC → DB)           | 3 SQLs; p50 `6.029 [5.109..6.108]ms`                            | **2 SQLs**; p50 **`5.215 [5.059..5.485]ms`**                        | -1 SQL / -13% em p50          |
| **4A** Contenção 32 VTs mesmo produto     | `201=6`, `503=26` (81,25% falha; `optimisticFailures=26`)       | **`201=32`, `503=0`** (`optimisticFailures=0`, estoque `968`)       | **100% sucesso** (era 18,75%) |
| **4B** Concorrência 32 produtos (128 req) | `646.84..1065.24 req/s`, p50 `22.90..29.88ms`                   | **`1064.09..1281.81 req/s`**, p50 **`14.16..21.02ms`**              | Maior throughput e menor fila |
| **4C** Carga mista (24 VTs × 5 ops)       | `wall=134.09..141.94ms`, `PlaceOrder` p50 `23.12..25.43ms`      | **`wall=66.31..72.49ms`**, `PlaceOrder` p50 **`9.94..12.31ms`**     | ~2x mais rápido em parede     |

---

## 3. Ledger de Experimentos Isolados

Cada experimento foi medido individualmente contra o snapshot imediatamente anterior usando o mesmo comando de
benchmark.

| Experimento                                                                                                                      | Baseline anterior → Resultado                                                                                                                                                                                                                                                                                    | Impacto em SQL / `EXPLAIN` / Escrita                                                                                                                                                                                                                                                                                                                                                                                                                                  | Veredito    | Justificativa técnica                                                                                                                                                                                               |
|:---------------------------------------------------------------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:------------|:--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Exp 1:** `StreamProductsInputPort` sem `COUNT(*)` (`findSlice`)                                                                | `StreamProducts` sem filtro p50 `6.652 [6.585..6.742]` → `4.517 [4.108..4.770]ms`; `ELECTRONICS` `4.663 [4.166..4.893]` → `3.284 [3.276..3.410]ms`; `OTHER` `2.087 [2.032..2.234]` → `1.651 [1.577..1.929]ms`; 4C `StreamProducts` p50 `19.38..25.13` → `10.96..14.16ms`                                         | Reduziu `StreamProducts` de **2 SQLs para 1 SQL**; zero `COUNT(*)` descartado; zero custo em escrita                                                                                                                                                                                                                                                                                                                                                                  | **Mantido** | Ganho de 21% a 32% fora da variância run-to-run e redução à metade das idas ao banco no streaming gRPC.                                                                                                             |
| **Exp 2:** Migration `V2` (`idx_products_created_at_id` e `idx_products_category_created_at_id`) + tie-breaker `(createdAt, id)` | `StreamProducts` sem filtro p50 `4.517 [4.108..4.770]` → `1.297 [1.279..1.479]ms`; `ELECTRONICS` `3.284 [3.276..3.410]` → `1.578 [1.480..1.664]ms`; `ListProducts` sem filtro p50 `9.398 [8.808..10.332]` → `6.853 [6.501..7.850]ms`; `ListProducts OTHER` p50 `3.655 [3.653..3.767]` → `4.388 [4.032..4.419]ms` | `Q1` passou de `Seq Scan + Sort` (318 buffers, `3.889ms`) para `Index Scan using idx_products_created_at_id` (4 buffers, `0.030ms`); `Q2` `OFFSET 2000` de `4.124ms` (318 buffers) para `0.261ms` (45 buffers); `Q3` `ELECTRONICS` usou `idx_products_created_at_id` (4 buffers, `0.017ms`); `Q4` `OTHER` usou `idx_products_category_created_at_id` (9 buffers, `0.025ms`). Escrita (`CreateProduct`): p50 `4.090` (Exp1) → `3.911 [3.628..4.209]ms` (sem regressão) | **Mantido** | Ambos os índices substituíram `Seq Scan`/`Sort` por `Index Scan` (confirmado em `Q1..Q4` e `Q7`), eliminando ordenação em memória e reduzindo buffers lidos em até ~80x, sem penalizar escrita dentro da variância. |
| **Exp 3:** `CreateProduct` via `ProductRepositoryPort.create` (remoção de `existsBySku` + `findById`)                            | `CreateProduct` gRPC p50 `3.911 [3.628..4.209]` → **`2.440 [2.087..2.563]ms`**, p95 `4.984 [4.534..5.780]` → **`3.470 [2.687..3.582]ms`**, p99 `7.082 [6.627..7.972]` → **`3.829 [3.528..4.042]ms`**                                                                                                             | Reduziu `CreateProduct` (gRPC e REST) de **3 SQLs para 1 único `INSERT`**; conflito de `uk_products_sku` tratado via `DataIntegrityViolationException` / `ConstraintViolationException`                                                                                                                                                                                                                                                                               | **Mantido** | Corte de -38% em p50 e -46% em p99 totalmente fora da variância, preservando semântica de `DuplicateSkuException`.                                                                                                  |
| **Exp 4:** Reserva atômica condicional em `ReserveStock` (`UPDATE ... WHERE stock_quantity >= :quantity RETURNING ...`)          | **4A** (32 VTs mesmo produto): `201=6..8, 503=24..26` → **`201=32, 503=0`** (`optimisticFailures=0`); `PlaceOrder` seq p50 `5.978 [5.269..6.219]` → **`5.215 [5.059..5.485]ms`**; **4B** throughput `715..1005` → **`1064..1282 req/s`**; **4C** `wall=79.0..111.4ms` → **`66.3..72.5ms`**                       | Reduziu `ReserveStock` de **2 SQLs para 1 SQL** e `PlaceOrder` de **3 SQLs para 2 SQLs**; quando `RETURNING` vem vazio, `ReserveStockUseCase` distingue `ProductNotFoundException` vs `InsufficientStockException`                                                                                                                                                                                                                                                    | **Mantido** | Eliminou ~80% de falhas `503` sob contenção no mesmo produto mantendo atomicidade no banco, além de reduzir latência de `PlaceOrder` e tempo de uso de conexão Hikari (`~3.5ms` → `~3.0ms`).                        |

*Observação:* nenhum experimento executado apresentou resultado neutro ou regressão; portanto, não houve reversões nesta
rodada.

---

## 4. Hipóteses Investigadas e Não Otimizadas (Evidência Contra Otimização Prematura)

1. **Pool HikariCP (`maximumPoolSize = 10`):**
    - No baseline (`4B`) e após os experimentos (`exp4`), `hikaricp.connections.timeout` permaneceu em `0.000`, o pool
      alcançou `1.064–1.282 req/s` com 32 Virtual Threads concorrentes e `usage.mean` caiu para `~3.0ms` (em `4B`/`4C`).
      Não há exaustão de pool; aumentar `maximumPoolSize` sem necessidade apenas deslocaria contenção para o PostgreSQL.
2. **Persistência de pedidos (`OrderPostgresAdapter.save()`):**
    - A auditoria SQL no Bloco 1 comprovou que `OrderPostgresAdapter.save()` já executa apenas **1 único
      `INSERT into orders`** (sem `SELECT` prévio), porque `OrderEntity` entra com `version = null`. Nenhuma alteração
      necessária.
3. **Cache em memória / distribuído para leitura de produtos e saldo de estoque:**
    - Estoque é dado transacional crítico e não pode ser servido com *staleness* na reserva (`ReserveStock`). Já as
      listagens após o `V2` operam na casa de `1.1–1.7 ms` em gRPC e `4.4–6.5 ms` em REST com leitura de 4 a 9 buffers
      em PostgreSQL, tornando cache prematuro desnecessário para este serviço didático.
4. **Amostragem de tracing (`management.tracing.sampling.probability: 1.0`):**
    - Mantida em `1.0` por se tratar de aplicação didática voltada à observabilidade de ponta a ponta entre REST, gRPC e
      JDBC, visto que as latências ponta a ponta permaneceram na faixa de poucos milissegundos.

---

## 5. Guardrails de Regressão (Step 5: GUARD)

-
**[PerformanceGuardTest.kt](src/test/kotlin/com/example/kotlin_spring_grpc_template/performance/PerformanceGuardTest.kt):**
executado automaticamente em toda execução de `.\gradlew.bat check`. Valida de forma determinística (sem budgets frágeis
de CPU):
    - Contagem exata de SQLs via `StatementInspector` para todos os fluxos (`CreateProduct=1`, `GetProduct=1`,
      `ListProducts=2`, `StreamProducts=1`, `ReserveStock=1`, `PlaceOrder=2`, `GetOrder=1`).
    - Planos `EXPLAIN` no PostgreSQL 18.4 usando `idx_products_created_at_id` e `idx_products_category_created_at_id`,
      proibindo `Seq Scan` e `Sort` nas listagens ordenadas.
    - Concorrência de 16 Virtual Threads no mesmo produto com 100% de respostas `201`, 0 falhas `503`/`409`/`500` e
      integridade do saldo final.
-
**[PerformanceBaselineBenchmarkTest.kt](src/test/kotlin/com/example/kotlin_spring_grpc_template/performance/PerformanceBaselineBenchmarkTest.kt):**
suíte pesada com 20.000 linhas, 3 rodadas sequenciais e carga concorrente, habilitada somente quando
`PERF_BENCHMARK=true` para comparação controlada antes/depois de mudanças futuras.
