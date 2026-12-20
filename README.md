# Kotlin Spring gRPC Template — Guia Didático com Arquitetura Hexagonal

Aplicação de referência para aprender **gRPC** na prática com **Kotlin 2.4**, **Java 25 LTS** (Virtual Threads),
**Spring Boot 4.2** (suporte nativo a Spring gRPC), **PostgreSQL 18.4** e **Arquitetura Hexagonal (Ports & Adapters)**
validada automaticamente por **ArchUnit (`archunit-junit6`)**.

O repositório implementa dois Bounded Contexts independentes no mesmo processo para demonstrar o ciclo completo do
protocolo:

- **`product`**: expõe um **Servidor gRPC** (Unary + Server-Streaming) e endpoints **REST** acionando exatamente as
  mesmas `InputPort`s do Core puro, persistindo no PostgreSQL 18.4.
- **`order`**: recebe requisições HTTP REST (`POST /api/v1/orders`) e consome o catálogo de `product` exclusivamente via
  **Cliente gRPC** (`BlockingStub` com *deadline* explícito e tradução de erros), sem importar nenhuma classe do pacote
  `product`.

---

## 1. O que é gRPC e como funciona por baixo do capô?

**gRPC** (*gRPC Remote Procedure Call*) é um framework RPC de código aberto criado pelo Google que permite a um serviço
chamar métodos em outro serviço remoto como se fossem chamadas locais fortemente tipadas.

Ele se apoia em três pilares técnicos:

1. **Transporte HTTP/2:**
    - **Multiplexação:** múltiplas requisições e respostas simultâneas trafegam em paralelo na mesma conexão TCP,
      evitando *head-of-line blocking* da camada HTTP/1.1.
    - **Compressão de cabeçalhos (HPACK):** reduz overhead de metadados repetidos.
    - **Streams nativos e Trailers:** uma única chamada pode transportar fluxos contínuos de mensagens; o código de
      resultado do gRPC (`grpc-status`) e metadados de erro (`error-code`) viajam em **HTTP/2 Trailers** ao final da
      resposta.
2. **Serialização Binária com Protocol Buffers (`proto3`):**
    - Em vez de enviar chaves textuais repetidas como no JSON (`{"priceInCents": 15000}`), o Protobuf serializa apenas a
      **tag numérica** do campo (`1`, `2`, `3`...), seu tipo de fio (*wire type*) e os bytes compactados do valor.
    - Isso gera payloads menores e serialização/desserialização mais rápida em CPU, mas com o trade-off de não ser
      legível diretamente por humanos sem o schema `.proto`.
3. **Contract-First e Geração de Código:**
    - O contrato é escrito primeiro no arquivo `.proto` (`src/main/proto/product/v1/product_catalog.proto`).
    - Ao rodar `.\gradlew.bat generateProto`, o compilador `protoc` + `protoc-gen-grpc-java` gera automaticamente as
      classes imutáveis de mensagens (`CreateProductGrpcRequest`, `ProductGrpcResponse`, etc.) e os stubs de servidor
      (`ProductCatalogServiceImplBase`) e cliente (`ProductCatalogServiceBlockingStub`).

---

## 2. Comparativo Técnico: gRPC vs. REST/JSON

| Dimensão                           | gRPC (Protobuf + HTTP/2)                                                                              | REST (JSON + HTTP/1.1 ou HTTP/2)                                                                          |
|:-----------------------------------|:------------------------------------------------------------------------------------------------------|:----------------------------------------------------------------------------------------------------------|
| **Formato de payload**             | Binário compacto (Protocol Buffers)                                                                   | Texto legível por humanos (JSON)                                                                          |
| **Contrato**                       | Obrigatório e estrito (`.proto`, *Contract-First*)                                                    | Opcional (OpenAPI/Swagger costuma ser documentado à parte)                                                |
| **Geração de clientes/servidores** | Nativa para várias linguagens a partir do `.proto`                                                    | Manual ou via geradores externos (OpenAPI Generator)                                                      |
| **Streaming**                      | Nativo em 4 modos (Unary, Server, Client, Bidirectional)                                              | Requer extensões separadas (SSE, WebSocket ou chunking)                                                   |
| **Suporte direto em navegadores**  | Limitado (exige proxy gRPC-Web ou Envoy)                                                              | Nativo (`fetch`, `curl`, qualquer navegador)                                                              |
| **Semântica de erros**             | `io.grpc.Status` (17 códigos) + `Metadata` trailers                                                   | Status HTTP + corpo JSON (ex.: RFC 9457 `ProblemDetail`)                                                  |
| **Quando faz mais sentido**        | Comunicação interna entre microsserviços, alta vazão, baixa latência, contratos poliglotas, streaming | APIs públicas, integração direta com browsers, ecossistemas onde legibilidade e cache HTTP são prioridade |

---

## 3. Os 4 Padrões de Comunicação do gRPC

1. **Unary RPC (`1 requisição -> 1 resposta`) — implementado neste projeto:**
    - Modelo tradicional pedido/resposta.
    - Implementado em `ProductGrpcService.kt`:
        - `CreateProduct(CreateProductGrpcRequest) returns (ProductGrpcResponse)`
        - `GetProduct(GetProductGrpcRequest) returns (ProductGrpcResponse)`
        - `ReserveStock(ReserveStockGrpcRequest) returns (ProductGrpcResponse)`
2. **Server-Streaming RPC (`1 requisição -> N respostas`) — implementado neste projeto:**
    - O cliente envia uma única requisição e o servidor envia uma sequência de mensagens pelo mesmo stream HTTP/2
      (`responseObserver.onNext(...)` repetidas vezes até `responseObserver.onCompleted()`).
    - Implementado em `ProductGrpcService.kt`:
        - `StreamProducts(StreamProductsGrpcRequest) returns (stream ProductGrpcResponse)`
3. **Client-Streaming RPC (`N requisições -> 1 resposta`) — conceito:**
    - O cliente envia múltiplas mensagens em fluxo e o servidor responde uma única vez ao final (comum em envio de lotes
      de telemetria ou upload em partes).
4. **Bidirectional-Streaming RPC (`N requisições <-> N respostas`) — conceito:**
    - Cliente e servidor enviam fluxos independentes de forma simultânea na mesma conexão HTTP/2 (comum em chat,
      cotações em tempo real e sincronização contínua).

---

## 4. Anatomia do Contrato `product_catalog.proto`

O contrato está em `src/main/proto/product/v1/product_catalog.proto`. Três decisões práticas de produção merecem
atenção:

1. **Tags numéricas imutáveis (`= 1`, `= 2`...):**
    - No formato binário, o nome do campo não trafega na rede — apenas o número. Renomear um campo mantém
      compatibilidade de fio, mas **mudar ou reutilizar o número de um campo já publicado quebra clientes antigos**.
2. **Enum sempre começando em `0` (`*_UNSPECIFIED`):**
    - Em `proto3`, campos ausentes recebem o valor padrão (`0` para enums e números, `""` para strings). Começar
      `ProductCategoryProto` com `PRODUCT_CATEGORY_PROTO_UNSPECIFIED = 0` permite ao servidor distinguir "campo não
      informado" de uma categoria real como `ELECTRONICS = 1`.
3. **Valores monetários em centavos (`int64 price_in_cents` + `string currency`):**
    - Protocol Buffers não possui `BigDecimal` nativo. Utilizar `double` ou `float` para valores financeiros introduz
      erros de arredondamento IEEE 754; usar `int64` em centavos garante precisão exata tanto no contrato quanto no
      banco de dados.
4. **Pacote Java gerado fora do `basePackage` (`com.example.contracts.product.v1`):**
    - Mantém o código gerado pelo `protoc` isolado das camadas de negócio em `com.example.kotlin_spring_grpc_template`,
      permitindo
      que `product` (server) e `order` (client) compartilhem o contrato sem criar acoplamento entre módulos no
      `HexagonalArchitectureTest`, enquanto o ArchUnit continua bloqueando qualquer import de Protobuf em `domain`,
      `application` e `shared`.

---

## 5. gRPC na Arquitetura Hexagonal (`Ports & Adapters`)

O gRPC é um **detalhe de transporte**, assim como HTTP REST ou Kafka. Por isso, ele vive exclusivamente nas bordas
(`driver/grpc` e `driven/grpc`), nunca no `domain` nem em `application`.

### Modelo Conceitual de Referência (*Explicit Architecture*)

A estrutura em camadas e módulos segue a **Explicit Architecture** (DDD + Hexagonal + Onion + Clean Architecture)
combinada com fatias verticais por funcionalidade (**Component / Package-by-Feature**):

![Explicit Architecture — Referência Conceitual](docs/arquitetura/explicit-architecture-onion.png)

*Fontes originais de Herberto Graca: [Explicit Architecture (2017)](https://herbertograca.com/2017/11/16/explicit-architecture-01-ddd-hexagonal-onion-clean-cqrs-how-i-put-it-all-together/) e [More than concentric layers (2018)](https://herbertograca.com/2018/07/07/more-than-concentric-layers/).*

| No diagrama (*Explicit Architecture*) | Neste template | Regra / Decisão aplicada |
|:---|:---|:---|
| **Primary / Driving Adapters** | `<modulo>/driver/<tech>/` (`web`, `grpc`, `kafka`, `scheduler`) | `driver` não acessa `domain`; aciona apenas `application/ports/in` e paginação pura. |
| **Ports** | `<modulo>/application/ports/{in,out}` + `TransactionPort` | Interfaces puras sem Spring, JPA, Jackson ou Protobuf (`ADR-001`). |
| **Application Layer** | `<modulo>/application/usecases/*UseCase` | Injeção direta de `*InputPort`; sem `Command/Query Bus` em memória por padrão (*"use only what you need"*). |
| **Domain Layer** | `<modulo>/domain/` + `shared/domain/` | Entidades ricas, VOs, eventos, domain services e `DomainException`. |
| **Component** (fatia pontilhada) | `<modulo>/` (`Package-by-Feature`) | Isolamento entre módulos garantido via `ArchUnit` (`slices()`). |
| **Secondary / Driven Adapters** | `<modulo>/driven/<tech>/` (`postgres`, `grpc`, `restclient`, `kafka`, `outbox`) | Implementa `ports/out`; integrações assíncronas usam Transactional Outbox quando necessárias (sem Event Bus em memória no core). |

Para o mapeamento completo e decisões nos exemplos `product`/`order`, consulte [docs/arquitetura/visao-geral-hexagonal.md](docs/arquitetura/visao-geral-hexagonal.md).

### Fluxo entre os módulos de exemplo (`product` e `order`)

```mermaid
flowchart LR
    subgraph External["Mundo Externo"]
        BrunoGrpc["Bruno 4.2+ (gRPC :9090)"]
        SwaggerRest["Swagger UI / Bruno (REST :8080)"]
    end

    subgraph ProductModule["Modulo product"]
        ProductGrpc["driver/grpc: ProductGrpcService"]
        ProductRest["driver/web: ProductController"]
        ProductIn["application/ports/in"]
        ProductCore["application/usecases + domain"]
        ProductDb["driven/postgres: ProductPostgresAdapter"]
    end

    subgraph OrderModule["Modulo order"]
        OrderRest["driver/web: OrderController"]
        OrderIn["application/ports/in"]
        OrderCore["application/usecases + domain"]
        OrderGrpcClient["driven/grpc: ProductCatalogGrpcAdapter"]
        OrderDb["driven/postgres: OrderPostgresAdapter"]
    end

    Postgres[("PostgreSQL 18.4")]
    BrunoGrpc -->|" HTTP/2 + Protobuf "| ProductGrpc
    SwaggerRest -->|" HTTP/1.1 + JSON "| ProductRest
    SwaggerRest -->|" HTTP/1.1 + JSON "| OrderRest
    ProductGrpc --> ProductIn
    ProductRest --> ProductIn
    ProductIn --> ProductCore
    ProductCore --> ProductDb --> Postgres
    OrderRest --> OrderIn --> OrderCore
    OrderCore --> OrderDb --> Postgres
    OrderCore -->|" ProductCatalogPort "| OrderGrpcClient
    OrderGrpcClient -->|" gRPC ReserveStock (deadline 2000ms) "| ProductGrpc
```

### Detalhes importantes de produção presentes no código

- **Deadlines explícitos no cliente gRPC (`ProductCatalogGrpcAdapter.kt`):** por padrão, chamadas gRPC sem deadline
  podem aguardar indefinidamente. Toda chamada usa `.withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)`, com valor
  configurado em `application.yaml` (`app.order.catalog-grpc.deadline-ms: 2000`) e injetado via `OrderBeanConfig`.
- **Circuit Breaker com Resilience4j (`OrderBeanConfig.kt` + `ProductCatalogGrpcAdapter.kt`):** integrado via
  `spring-cloud-starter-circuitbreaker-resilience4j` (`resilience4j.circuitbreaker.instances.product-catalog`), com
  `disable-thread-pool: true` e `disable-time-limiter: true` para manter execução direta em Virtual Threads e respeitar o
  deadline gRPC. Apenas falhas de infraestrutura (`CatalogServiceUnavailableException`) abrem o circuito (*fail-fast* para
  HTTP `503`); erros de negócio (`404`, `422`, `400`) são ignorados.
- **Chamada RPC fora da transação JDBC (`PlaceOrderUseCase.kt`):** `productCatalogPort.reserveStock(...)` executa antes
  de `transactionPort.execute { orderRepositoryPort.save(order) }` para não prender conexões do pool HikariCP durante
  I/O de rede.
- **Concorrência no estoque (`ProductEntity.kt`):** coluna `version` com `@Version` (Optimistic Locking) evita
  sobrescrita silenciosa de saldo em reservas concorrentes; conflitos são traduzidos para HTTP `409 Conflict` no REST e
  `Status.ABORTED` no gRPC.

---

## 6. Mapeamento de Erros: REST (RFC 9457) vs. gRPC (`Status` + `Metadata`)

As exceções de domínio estendem `shared/domain/DomainException` e carregam apenas um `code` estável e uma
`ErrorCategory` pura. As bordas globais (`config/web/GlobalExceptionHandler.kt` e
`config/grpc/GlobalGrpcExceptionHandler.kt`) traduzem cada categoria para o protocolo correspondente:

| `ErrorCategory` / Exceção                           | REST (`ProblemDetail` RFC 9457) | gRPC (`io.grpc.Status`)   | Trailer `Metadata` gRPC                   |
|:----------------------------------------------------|:--------------------------------|:--------------------------|:------------------------------------------|
| `NOT_FOUND` (ex.: `ProductNotFoundException`)       | `404 Not Found`                 | `NOT_FOUND` (5)           | `error-code: PRODUCT_NOT_FOUND`           |
| `CONFLICT` (ex.: `DuplicateSkuException`)           | `409 Conflict`                  | `ALREADY_EXISTS` (6)      | `error-code: DUPLICATE_SKU`               |
| `BUSINESS_RULE` (ex.: `InsufficientStockException`) | `422 Unprocessable Content`     | `FAILED_PRECONDITION` (9) | `error-code: INSUFFICIENT_STOCK`          |
| `VALIDATION` / `IllegalArgumentException`           | `400 Bad Request`               | `INVALID_ARGUMENT` (3)    | `error-code` quando `DomainException`     |
| `UNAUTHORIZED`                                      | `401 Unauthorized`              | `UNAUTHENTICATED` (16)    | `error-code`                              |
| `FORBIDDEN`                                         | `403 Forbidden`                 | `PERMISSION_DENIED` (7)   | `error-code`                              |
| `EXTERNAL_DEPENDENCY`                               | `503 Service Unavailable`       | `UNAVAILABLE` (14)        | `error-code: CATALOG_SERVICE_UNAVAILABLE` |
| `OptimisticLockingFailureException`                 | `409 Conflict`                  | `ABORTED` (10)            | —                                         |

---

## 7. Laboratório Prático Passo a Passo (Windows PowerShell)

Os comandos abaixo foram validados para **PowerShell no Windows** com **Rancher Desktop** e **Java 25 LTS**.

### Passo 1: Subir o PostgreSQL 18.4 e executar a suíte completa de testes

```powershell
# 1. Sobe o PostgreSQL 18.4 definido em compose.yaml
docker compose up -d

# 2. Executa compilação, Protobuf, ArchUnit (32 regras), unitários, slices Web/gRPC/JPA, ITs e E2E HTTP/2 real
.\gradlew.bat check
```

### Passo 2: Iniciar a aplicação localmente

```powershell
.\gradlew.bat bootRun
```

Portas expostas em execução local:

- **HTTP REST + Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **Servidor gRPC (HTTP/2 plaintext):** `localhost:9090` (com **gRPC Server Reflection** habilitado em ambiente local;
  em produção pública, recomenda-se desabilitar com `spring.grpc.server.reflection.enabled: false`).

---

### Passo 3: Testar o Servidor gRPC diretamente no Bruno 4.2.1+

1. Abra o **Bruno**, crie uma nova requisição e escolha o tipo **gRPC**.
2. No endereço do servidor, informe: `grpc://localhost:9090` (sem TLS).
3. Acione a descoberta automática via **Server Reflection** (ou importe manualmente
   `src/main/proto/product/v1/product_catalog.proto`). O serviço `product.v1.ProductCatalogService` aparecerá com os 4
   métodos abaixo:

#### 3.1. Unary RPC — `CreateProduct`

Selecione `product.v1.ProductCatalogService/CreateProduct` e envie:

```json
{
  "sku": "NB-GRPC-01",
  "name": "Notebook gRPC Studio",
  "category": "PRODUCT_CATEGORY_PROTO_ELECTRONICS",
  "price_in_cents": 650000,
  "currency": "BRL",
  "initial_stock": 10
}
```

Copie o campo `id` (UUID) retornado na resposta.

#### 3.2. Unary RPC — `GetProduct`

Selecione `product.v1.ProductCatalogService/GetProduct` e informe o `id` copiado:

```json
{
  "product_id": "<COLE-O-UUID-AQUI>"
}
```

#### 3.3. Server-Streaming RPC — `StreamProducts`

Cadastre um segundo produto (ex.: categoria `PRODUCT_CATEGORY_PROTO_BOOKS`), depois selecione
`product.v1.ProductCatalogService/StreamProducts` e envie:

```json
{
  "category_filter": "PRODUCT_CATEGORY_PROTO_ELECTRONICS",
  "max_results": 10
}
```

Observe no painel do Bruno as mensagens chegando como um fluxo de respostas individuais no mesmo stream HTTP/2 até o
encerramento com status `OK`.

#### 3.4. Testando erros e trailers gRPC — `ReserveStock`

Selecione `product.v1.ProductCatalogService/ReserveStock` e tente reservar mais itens do que o estoque disponível:

```json
{
  "product_id": "<COLE-O-UUID-AQUI>",
  "quantity": 999
}
```

Observe o status retornado **`FAILED_PRECONDITION (9)`**, a descrição em português e os trailers de metadados
`error-code: INSUFFICIENT_STOCK` e `error-category: BUSINESS_RULE`.

---

### Passo 4: Testar o fluxo completo REST → gRPC Client → gRPC Server

1. Acesse o Swagger UI em `http://localhost:8080/swagger-ui.html` (ou crie uma requisição HTTP no Bruno).
2. Execute `POST http://localhost:8080/api/v1/orders` com o `productId` criado anteriormente:

```json
{
  "productId": "<COLE-O-UUID-AQUI>",
  "quantity": 3
}
```

O que acontece internamente:

1. `OrderController` (REST) recebe o JSON e aciona `PlaceOrderUseCase`.
2. `PlaceOrderUseCase` chama `ProductCatalogPort.reserveStock(...)` fora da transação local.
3. `ProductCatalogGrpcAdapter` (gRPC Client) abre/reutiliza o canal HTTP/2 `product-catalog` (`localhost:9090`) com
   deadline de `2000ms` e invoca o método RPC `ReserveStock` no `ProductGrpcService`.
4. `ProductGrpcService` executa `ReserveStockUseCase`, decrementa o estoque no PostgreSQL 18.4 e devolve o
   `ProductGrpcResponse`.
5. `PlaceOrderUseCase` persiste o pedido no PostgreSQL e devolve `201 Created` com `totalPriceInCents` calculado.
6. Se você tentar comprar `quantity: 50`, o servidor gRPC retorna `FAILED_PRECONDITION`, o cliente gRPC traduz para
   `OrderInsufficientStockException` e o `GlobalExceptionHandler` devolve HTTP **`422 Unprocessable Content`** em
   formato RFC 9457 (`ProblemDetail`).

---

## 8. Pirâmide de Testes e Estratégia de Qualidade

O template define uma pirâmide de **7 camadas automatizadas** desenhada para ser reutilizada em qualquer Bounded Context
(`<modulo>`) derivado deste quickstart, separando velocidade de feedback, isolamento de adaptadores e validação real de
rede/banco:

```text
                      ▲
                     / \
                    /E2E\                 HTTP + gRPC TCP/HTTP/2 reais (@LocalGrpcServerPort, Health/Reflection)
                   /-----\
                  / IT +  \               @SpringBootTest + @AutoConfigureTestGrpcTransport + StatementInspector (+ benchmarks)
                 /---------\
                / ArchUnit  \             HexagonalArchitectureTest (regras hexagonais, pureza do Core, isolamento)
               /-------------\
              / @DataJpaTest  \           Adaptadores driven/postgres contra PostgreSQL real + Flyway
             /-----------------\
            / gRPC Stubs InProc \         driver/grpc (server + handler) e driven/grpc (client + deadlines/Status) via InProcessServerBuilder
           /---------------------\
          /  Web Slices (MockMvc) \       @WebMvcTest + MockMvcTester + Fakes das InputPorts + RFC 9457
         /-------------------------\
        / Unitários Domínio + Aplic \     domain (agregados, VOs, políticas) e application (Use Cases com Fakes, sem Spring)
       /_____________________________\
```

| Camada                               | O que valida                                                                                                         | Convenção em `src/test`                          | Padrão / Ferramentas                                                                                          |
|:-------------------------------------|:---------------------------------------------------------------------------------------------------------------------|:-------------------------------------------------|:--------------------------------------------------------------------------------------------------------------|
| **Unitários de Domínio & Aplicação** | Regras puras, agregados, invariantes de VOs, políticas e orquestração dos Use Cases sem Spring                       | `<modulo>/domain/`, `<modulo>/application/`      | JUnit 6 puro + **Fakes em memória** (`RepositoryPort`, `TransactionPort`) em vez de mocks frágeis             |
| **Web Slices**                       | Roteamento HTTP, serialização JSON, Bean Validation e matriz de erros RFC 9457                                       | `<modulo>/driver/web/`                           | `@WebMvcTest` + **`MockMvcTester`** fluente (AssertJ) + Fakes das `InputPort`s + `GlobalExceptionHandler`     |
| **gRPC Stubs In-Process**            | Contrato `.proto`, deadlines (`DEADLINE_EXCEEDED`), mapeamento de `Status`, streaming e `GlobalGrpcExceptionHandler` | `<modulo>/driver/grpc/`, `<modulo>/driven/grpc/` | `InProcessServerBuilder` / `InProcessChannelBuilder` (equivalente ao WireMock para gRPC), sem rede nem Spring |
| **Slices de Persistência**           | Migrations Flyway, queries JPA/SQL nativas, constraints únicas e paginação determinística                            | `<modulo>/driven/postgres/`                      | `@DataJpaTest` + `@AutoConfigureTestDatabase(replace = NONE)` + Testcontainers `postgres:18.4`                |
| **Governança Arquitetural**          | Pureza do Core, isolamento entre Bounded Contexts, sufixos e fronteiras de adaptadores                               | `architecture/`                                  | `HexagonalArchitectureTest` (ArchUnit JUnit 6, sem `allowEmptyShould` no Core)                                |
| **Integração & Guardrails SQL**      | Fluxo completo entre camadas com orçamento de queries (`StatementInspector`), além de benchmarks sob demanda         | `integration/`, `performance/` e raiz            | `@SpringBootTest` + `@AutoConfigureMockMvc` + `@AutoConfigureTestGrpcTransport` + [PERF.md](PERF.md)          |
| **E2E Real HTTP + gRPC TCP/HTTP/2**  | Tomcat + Netty gRPC em porta efêmera real (sem transporte in-process), `grpc.health.v1.Health` e `ServerReflection`  | `e2e/`                                           | `@SpringBootTest(RANDOM_PORT)` + `@LocalGrpcServerPort` + `java.net.http.HttpClient`                          |

### Referência concreta neste quickstart (módulos de exemplo `product` e `order`)

Os módulos `product` e `order` servem apenas como **implementação de exemplo** — atualmente exercitados por **18 suítes
ativas totalizando 126 testes** em `.\gradlew.bat check`, além de **4 benchmarks sob demanda** documentados em
[PERF.md](PERF.md). Ao criar o seu próprio domínio, consulte os arquivos abaixo como molde por camada:

- **Domínio & Aplicação:** `product/domain/ProductTest.kt`, `product/application/ProductUseCasesTest.kt`,
  `order/domain/OrderTest.kt` e `order/application/PlaceOrderUseCaseTest.kt`.
- **Web Slices (`MockMvcTester`) & Hardening HTTP:** `product/driver/web/ProductControllerTest.kt`,
  `order/driver/web/OrderControllerTest.kt` e `config/web/WebHardeningTest.kt`.
- **gRPC Stubs In-Process:** `product/driver/grpc/ProductGrpcServiceTest.kt` (servidor),
  `order/driven/grpc/ProductCatalogGrpcAdapterTest.kt` (cliente) e
  `config/grpc/GlobalGrpcExceptionHandlerTest.kt`.
- **Persistência & Transações (`@DataJpaTest`):** `product/driven/postgres/ProductPostgresAdapterTest.kt`,
  `order/driven/postgres/OrderPostgresAdapterTest.kt` e `config/database/SpringTransactionAdapterTest.kt`.
- **Governança, Integração, Guardrails e E2E:** `architecture/HexagonalArchitectureTest.kt`,
  `integration/ProductGrpcAndOrderIntegrationTest.kt`, `performance/PerformanceGuardTest.kt` e
  `e2e/OrderAndCatalogE2EIT.kt`.

Consulte também os padrões detalhados de implementação em
[docs/padroes/padroes-kotlin-spring-boot-4-e-grpc.md](docs/padroes/padroes-kotlin-spring-boot-4-e-grpc.md).

---

## 9. Uso como Template GitHub (`kotlin-spring-grpc-template`)

Para derivar um novo serviço a partir deste repositório (**Use this template**), consulte o roteiro de **Dia 0** em
[docs/template-bootstrap.md](docs/template-bootstrap.md) e o playbook de **Dia 1+** para entregas a partir de PRD, Design
Doc, Feature ou História em [docs/fluxo-demandas-e-features.md](docs/fluxo-demandas-e-features.md) (com prompts prontos
para **Antigravity**, **OpenAI Codex**, **Cursor** e **Claude Code**):

> **Descoberta única via `AGENTS.md`:** este repositório utiliza exclusivamente [AGENTS.md](AGENTS.md) na raiz (sem
> `CLAUDE.md`). Em sessões do **Claude Code** sem auto-load de `AGENTS.md`, comece o primeiro comando com
> `Leia AGENTS.md e ...`.

1. **Identidade do projeto e build:** atualize `rootProject.name` em `settings.gradle.kts`, `spring.application.name` em
   `src/main/resources/application.yaml` e o título do Swagger em `OpenApiConfig.kt`.
2. **Pacote base (`com.example.kotlin_spring_grpc_template`):** renomeie os pacotes em `src/main/kotlin` e
   `src/test/kotlin`, ajustando a declaração `package` na linha 1 de `HexagonalArchitectureTest.kt`. Mantenha os
   contratos `.proto` gerando em um pacote IDL externo ao `basePackage` (ex.: `com.example.contracts.*`) para preservar o
   desacoplamento entre produtores e consumidores.
3. **O que manter como base fixa do template:**
    - Kernel `shared/` (`DomainException`, `ErrorCategory`, `EntityId`, `PageQuery`/`PageResult`, `TransactionPort`).
    - Infraestrutura transversal em `config/` (`GlobalExceptionHandler`, `HttpSecurityHeadersFilter`,
      `RequestBodySizeLimitFilter`, `GlobalGrpcExceptionHandler`, `SpringTransactionAdapter`, `OpenApiConfig`), perfil
      de produção `src/main/resources/application-prod.yaml` e flags globais de resiliência
      (`spring.cloud.circuitbreaker.resilience4j.disable-thread-pool: true` e `disable-time-limiter: true`).
    - Governança e infraestrutura de testes: `architecture/HexagonalArchitectureTest.kt`, `config/` slices,
      `TestcontainersConfiguration.kt`, `AGENTS.md` e a estrutura da pirâmide descrita na Seção 8.
4. **Exemplos do quickstart para substituir pelo domínio real:**
    - Pacotes de exemplo `product` e `order` em `src/main/kotlin` e `src/test/kotlin` (incluindo os testes de
      integração/E2E vinculados a eles) e a instância de Circuit Breaker `product-catalog` em `application.yaml`.
    - Contrato `src/main/proto/product/v1/product_catalog.proto`, endpoints/coleções de exemplo e a migration de exemplo
      `V1__create_products_and_orders.sql` (padrão recomendado em banco existente: criar
      `V2__drop_template_examples.sql` + `V3__<schema_real>.sql`; em Dia 0 antes do primeiro banco, é possível
      substituir a `V1` diretamente).
5. **Ao criar cada novo Bounded Context (`<modulo>`):** siga
   [docs/fluxo-demandas-e-features.md](docs/fluxo-demandas-e-features.md), replique
   `<modulo>/{domain,application,driver,driven,config}`, configure clientes gRPC em
   `spring.grpc.client.channel.<nome>.target` com deadline explícito + Circuit Breaker Resilience4j fora de
   `TransactionPort`, e implemente os testes nas camadas aplicáveis da pirâmide.
6. **Gate de qualidade:** execute `.\gradlew.bat check` antes de publicar alterações para validar ArchUnit, unitários,
   slices Web/gRPC/JPA, ITs e E2E HTTP/2 real.

---

## 10. Mapa de Leitura Recomendada do Código

Para estudar o projeto em ordem crescente de complexidade:

1. **Contrato:** `src/main/proto/product/v1/product_catalog.proto`
2. **Servidor gRPC:**
   `src/main/kotlin/com/example/kotlin_spring_grpc_template/product/driver/grpc/services/ProductGrpcService.kt`
3. **Erros globais gRPC vs. REST:**
    - `src/main/kotlin/com/example/kotlin_spring_grpc_template/config/grpc/GlobalGrpcExceptionHandler.kt`
    - `src/main/kotlin/com/example/kotlin_spring_grpc_template/config/web/GlobalExceptionHandler.kt`
4. **Cliente gRPC + Canal Nomeado + Deadline:**
    - `src/main/kotlin/com/example/kotlin_spring_grpc_template/order/config/beans/OrderBeanConfig.kt`
    - `src/main/kotlin/com/example/kotlin_spring_grpc_template/order/driven/grpc/adapters/ProductCatalogGrpcAdapter.kt`
5. **Stubs gRPC In-Process, Governança Arquitetural, Integração e E2E Real:**
    - `src/test/kotlin/com/example/kotlin_spring_grpc_template/order/driven/grpc/ProductCatalogGrpcAdapterTest.kt`
    - `src/test/kotlin/com/example/kotlin_spring_grpc_template/architecture/HexagonalArchitectureTest.kt`
    - `src/test/kotlin/com/example/kotlin_spring_grpc_template/integration/ProductGrpcAndOrderIntegrationTest.kt`
    - `src/test/kotlin/com/example/kotlin_spring_grpc_template/e2e/OrderAndCatalogE2EIT.kt`

---

## 11. Documentação Técnica e Contexto para Agentes

- **Regras para Agentes de IA:** [AGENTS.md](AGENTS.md)
- **Bootstrap de Novo Serviço (`Dia 0`):** [docs/template-bootstrap.md](docs/template-bootstrap.md)
- **Fluxo para PRDs, Design Docs, Features e Histórias (`Dia 1+`):**
  [docs/fluxo-demandas-e-features.md](docs/fluxo-demandas-e-features.md)
- **Governança de Branches, Stacked PRs e CI/CD:** [docs/ci-cd-e-branches.md](docs/ci-cd-e-branches.md)
- **Ledger de Performance e Guardrails SQL:** [PERF.md](PERF.md)
- **Template de Referência (Arquitetura
  Hexagonal):** [docs/arquitetura/TEMPLATE_HEXA_ARCHITECTURE.md](docs/arquitetura/TEMPLATE_HEXA_ARCHITECTURE.md)
- **Referência Visual (*Explicit Architecture*):** [docs/arquitetura/explicit-architecture-onion.png](docs/arquitetura/explicit-architecture-onion.png) e
  [docs/arquitetura/visao-geral-hexagonal.md](docs/arquitetura/visao-geral-hexagonal.md)
- **Índice da Documentação (`docs/`):** [docs/README.md](docs/README.md)
    - Endpoints (gRPC e REST): `docs/endpoints/`
    - Visão arquitetural e diagramas: `docs/arquitetura/`
    - Decisões arquiteturais (ADRs): `docs/decisoes/`
    - Padrões de código e testes: `docs/padroes/`
