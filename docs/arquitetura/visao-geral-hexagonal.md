# Visão Geral da Arquitetura Hexagonal

Este documento descreve como o template normativo de
[TEMPLATE_HEXA_ARCHITECTURE.md](TEMPLATE_HEXA_ARCHITECTURE.md) foi concretizado neste repositório para isolar o
protocolo **gRPC** nas bordas da aplicação.

---

## 1. Modelo Conceitual: Explicit Architecture (Herberto Graca)

A estrutura deste projeto segue os princípios da **Explicit Architecture** (*DDD + Hexagonal / Ports & Adapters + Onion +
Clean Architecture*), mantendo apenas os mecanismos necessários para um serviço Spring Boot + gRPC pragmático:

![Explicit Architecture — Onion / Hexagonal / DDD / Component](explicit-architecture-onion.png)

> **Fontes originais de referência (Herberto Graca):**
> - [Explicit Architecture (2017)](https://herbertograca.com/2017/11/16/explicit-architecture-01-ddd-hexagonal-onion-clean-cqrs-how-i-put-it-all-together/)
> - [More than concentric layers (2018)](https://herbertograca.com/2018/07/07/more-than-concentric-layers/)

| Conceito na *Explicit Architecture* | Onde vive neste template | Regra / Decisão neste repositório |
|:---|:---|:---|
| **Primary / Driving Adapters** (`API Controllers`, `Console`) | `<modulo>/driver/<tech>/` (`web`, `grpc`, `kafka`, `scheduler`) | Fronteira estrita: `driver` **não acessa `domain`**; interage apenas com `application/ports/in` e `shared/application/pagination`. |
| **Ports** (borda vermelha do hexágono) | `<modulo>/application/ports/in` (`*InputPort`, `commands`, `queries`, `results`), `ports/out` e `shared/application/ports/out/TransactionPort` | Contratos puros sem Spring, JPA, Jackson ou Protobuf (`ADR-001`). |
| **Application Layer** (`App. Services`, `C/Q Handlers`) | `<modulo>/application/usecases/*UseCase` | Injeção direta de `*InputPort` nos adaptadores `driver`; **sem `Command/Query Bus` em memória** por padrão (*"use only what you need"*). |
| **Domain Layer** (`Domain Services` + `Domain Model`) | `<modulo>/domain/` (`models`, `valueobjects`, `services`, `events`, `exceptions`) + `shared/domain/` | `domain/services` é criado apenas quando há regra pura multi-agregado. |
| **Component** (fatia vertical pontilhada — artigo de 2018) | Cada Bounded Context `<modulo>/` (`Package-by-Feature`) | Isolamento horizontal e aciclicidade garantidos via `slices().matching("$basePackage.(*)..")`. |
| **Secondary / Driven Adapters** (`ORM`, `Queue`, etc.) | `<modulo>/driven/<tech>/` (`postgres`, `grpc`, `restclient`, `kafka`, `outbox`) | Implementa `application/ports/out` convertendo modelos de domínio para tecnologia concreta. |
| **Event Bus / Event Listeners** | Omitido no core em memória por padrão | Para integração assíncrona real, adotar **Transactional Outbox** (`driven/postgres/outbox`) + broker (Kafka/RabbitMQ). |
| **Composition Root / Wiring** *(fora dos anéis)* | `<modulo>/config/` (`beans/`, `properties/`) e `config/` raiz | `config/` raiz depende apenas de `shared/`; adaptadores nunca importam `config/`. |

> **Notas sobre os módulos de exemplo (`product/`):**
> - **`ProductDomainEvent.kt`:** declarado como molde estrutural de `sealed interface : DomainEvent`, ainda sem
>   *Event Bus* ativo no quickstart por não haver requisito assíncrono neste exemplo.
> - **`ReserveStockUseCase.kt`:** delega a reserva para `UPDATE ... RETURNING` atômico no PostgreSQL para eliminar
>   contenção de *optimistic locking* sob Virtual Threads (ver [PERF.md](../../PERF.md)), mantendo
>   `Product.reserveStock(quantity)` no agregado como regra de domínio pura coberta por testes unitários.

---

## 2. Organização de Módulos (Package-by-Feature)

Sob o pacote raiz `com.example.kotlin_spring_grpc_template`, existem quatro fatias de primeiro nível sem dependências
cíclicas:

| Pacote    | Papel                                                                                                                                         | Dependências permitidas no projeto                                                                                      |
|:----------|:----------------------------------------------------------------------------------------------------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------|
| `shared`  | Kernel transversal 100% puro (`DomainException`, `ErrorCategory`, `EntityId`, `DomainEvent`, `PageQuery`, `PageResult`, `TransactionPort`)    | Apenas `shared`, `java..`, `kotlin..`                                                                                   |
| `config`  | Infraestrutura global única do processo (`SpringTransactionAdapter`, `GlobalExceptionHandler`, `GlobalGrpcExceptionHandler`, `OpenApiConfig`) | Apenas `shared` e frameworks externos                                                                                   |
| `product` | Bounded Context de catálogo e controle de estoque (Servidor gRPC + REST + PostgreSQL)                                                         | Apenas `product`, `shared`, contrato externo `com.example.contracts.product.v1` nas bordas e frameworks nos adaptadores |
| `order`   | Bounded Context de pedidos consumindo `product` exclusivamente via Cliente gRPC                                                               | Apenas `order`, `shared`, contrato externo `com.example.contracts.product.v1` nas bordas e frameworks nos adaptadores   |

> Os módulos `product` e `order` **não importam nenhuma classe um do outro**. A comunicação entre eles ocorre
> exclusivamente pelo contrato Protobuf (`src/main/proto/product/v1/product_catalog.proto`) sobre gRPC (HTTP/2 em
> runtime;
> transporte In-Process em testes).

---

## 3. Fluxo Ponta a Ponta (REST → gRPC Client → gRPC Server → PostgreSQL)

```mermaid
sequenceDiagram
    actor Client as Cliente HTTP (Swagger / Bruno)
    participant OC as OrderController (order/driver/web)
    participant POUC as PlaceOrderUseCase (order/application)
    participant GrpcCli as ProductCatalogGrpcAdapter (order/driven/grpc)
    participant GrpcSrv as ProductGrpcService (product/driver/grpc)
    participant RSUC as ReserveStockUseCase (product/application)
    participant ProdDB as ProductPostgresAdapter (product/driven/postgres)
    participant OrderDB as OrderPostgresAdapter (order/driven/postgres)
    participant PG as PostgreSQL 18.4
    Client ->> OC: POST /api/v1/orders {productId, quantity}
    OC ->> POUC: execute(PlaceOrderCommand)
    Note over POUC: Chamada gRPC executada FORA<br/>da transacao JDBC local
    POUC ->> GrpcCli: reserveStock(productId, quantity)
    Note over GrpcCli: Protegido por Circuit Breaker<br/>(Resilience4j product-catalog)
    GrpcCli ->> GrpcSrv: gRPC ReserveStock (HTTP/2, deadline=2000ms)
    GrpcSrv ->> RSUC: execute(ReserveStockCommand)
    RSUC ->> ProdDB: TransactionPort.execute { reserveStock(id, quantity) }
    ProdDB ->> PG: UPDATE products ... WHERE stock_quantity >= ? RETURNING *
    PG -->> ProdDB: Produto atualizado
    ProdDB -->> RSUC: Product
    RSUC -->> GrpcSrv: ProductResult
    GrpcSrv -->> GrpcCli: ProductGrpcResponse (ou StatusException + Metadata)
    GrpcCli -->> POUC: CatalogProductSnapshot
    POUC ->> OrderDB: TransactionPort.execute { save(Order) }
    OrderDB ->> PG: INSERT INTO orders
    PG -->> OrderDB: Order persistida
    OrderDB -->> POUC: Order
    POUC -->> OC: OrderResult
    OC -->> Client: 201 Created (OrderWebResponse)
```

---

## 4. Fronteiras Garantidas pelo ArchUnit (`HexagonalArchitectureTest`)

A suíte `src/test/kotlin/com/example/kotlin_spring_grpc_template/architecture/HexagonalArchitectureTest.kt` executa a
governança automatizada em todo build (`.\gradlew.bat check` / `./gradlew check`):

1. **Camadas e Contenção Estrutural:** exceto pela classe `*Application` diretamente no pacote raiz
   (`com.example.kotlin_spring_grpc_template`), todas as classes em subpacotes (`product/`, `order/`, `shared/` e
   `config/`) precisam residir em `domain`, `application`, `driver`, `driven` ou `config`, respeitando a direção de
   dependências (`driver` e `driven` → `application` → `domain`, com `config` apenas compondo as camadas e sem ser
   acessada por nenhuma).
2. **Pureza do Core (sem `allowEmptyShould` nas regras críticas):** `domainShouldBePure` e
   `applicationShouldOnlyDependOnDomainAndStdlib` aplicam *whitelist* estrita (`..domain..`, `..application..`,
   `java.lang..`, `java.util..`, `java.time..`, `java.math..`, `java.io.Serializable`/`java.io.Serial`, `kotlin..`,
   anotações JetBrains/JSpecify). Qualquer import de Spring, JPA, Jackson, `java.sql..`, `java.net..`, `java.io.*`,
   `java.nio..`, logging (`org.slf4j..`, ausente no Core) ou Protobuf (`com.example.contracts..`) quebra o build
   imediatamente.
3. **Fronteiras Finas de Adaptadores:**
    - `driver` interage apenas com `application.ports.in` e paginação pura (sem tocar `domain`, `usecases`, `ports.out`,
      `driven` ou `config`).
    - `driven` implementa `application.ports.out` (sem tocar `driver`, `ports.in`, `usecases` ou `config`).
4. **Isolamento de Módulos e Aciclicidade:** `slices().matching("com.example.kotlin_spring_grpc_template.(*)..")` proíbe
   dependências entre `product`, `order` e `config` (exceto consumo de `shared`) e proíbe ciclos.
5. **Convenções e Blindagem JPA/Spring/gRPC:** valida sufixos obrigatórios (`*UseCase`, `*InputPort`, `*Port`,
   `*Command`, `*Query`, `*Result`, `*Controller`, `*GrpcService`, `*Adapter`, `*MapperKt`, `*Entity`, `*Exception`),
   restringe implementações de `io.grpc.BindableService` a `..driver.grpc.services..`, proíbe `io.grpc..`,
   `com.google.protobuf..` e `..contracts..` em `..driver.web..` e `..driven.postgres..`, proíbe
   `@Service`/`@Component`/`@Transactional` em `usecases`, exige que exceções de domínio estendam
   `shared.domain.DomainException` e bloqueia Kotlin `data class` ou Java `record` em `@Entity`.
6. **Higiene de Código:** bloqueia *field injection*, `System.out`/`println`, `java.util.logging` e lançamento de
   exceções genéricas (`Exception`, `RuntimeException`, `Throwable`, `Error`).

---

## 5. Decisões Arquiteturais Relacionadas

- [ADR-001: Isolamento de contratos Protobuf fora do
  `basePackage`](../decisoes/ADR-001-isolamento-contratos-protobuf-fora-base-package.md)
- [ADR-002: Representação monetária em centavos (
  `int64`)](../decisoes/ADR-002-representacao-monetaria-em-centavos-int64.md)
- [ADR-003: Comunicação síncrona gRPC com deadlines fora da transação JDBC](../decisoes/ADR-003-comunicacao-sincrona-grpc-com-deadlines-fora-transacao-jdbc.md)
- [ADR-004: Tradução unificada de erros para RFC 9457 e
  `io.grpc.Status`](../decisoes/ADR-004-traducao-unificada-de-erros-rfc9457-e-grpc-status.md)
- [ADR-005: Contratos OpenAPI/Swagger em interfaces separadas das
  controllers](../decisoes/ADR-005-contratos-openapi-em-interfaces-separadas-das-controllers.md)
