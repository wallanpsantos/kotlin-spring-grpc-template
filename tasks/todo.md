# Lista de Tarefas (`tasks/todo.md`)

> Rastreamento incremental de implementação conforme `tasks/plan.md` e `docs/`.
> **Nota para novos serviços derivados deste template:** este histórico documenta a construção dos módulos de exemplo do
> quickstart; no bootstrap de **Dia 0**, zere ou substitua estas tarefas pelas demandas reais do novo serviço.

## Task 1: Infraestrutura de Build, PostgreSQL 18.4, Contrato `.proto`, Flyway e ArchUnit

**Descrição:** Configurar starters gRPC Server, Reflection (`grpc-services`), starters de teste do Spring Boot 4.2.0,
`archunit-junit6:1.5.1`, bloco `allOpen`, imagem `postgres:18.4`, contrato `product_catalog.proto`, migration Flyway
`V1` e `HexagonalArchitectureTest.kt`.

**Critérios de aceitação:**

- [x] `build.gradle.kts` inclui `spring-boot-starter-grpc-server`, `io.grpc:grpc-services`,
  `spring-boot-starter-grpc-server-test`, `spring-boot-starter-webmvc-test`, `archunit-junit6:1.5.1` e bloco `allOpen`
- [x] `compose.yaml` e `TestcontainersConfiguration.kt` usam `postgres:18.4`
- [x] `src/main/proto/product/v1/product_catalog.proto` define `ProductCatalogService` com 3 Unary RPCs e 1
  Server-Streaming RPC em `com.example.contracts.product.v1`
- [x] `HexagonalArchitectureTest.kt` criado a partir de `HexagonalArchitectureTest.md` alterando apenas o `package` na
  linha 1

**Verificação:**

- [x] `.\gradlew.bat generateProto` gera classes Protobuf e `ProductCatalogServiceGrpc.java`
- [x] `.\gradlew.bat test --tests "com.example.demo_spring_grpc.architecture.HexagonalArchitectureTest"` passa

**Dependências:** Nenhuma

---

## Task 2: Kernel `shared/` e Infraestrutura Global `config/`

**Descrição:** Implementar o kernel puro (`shared/domain`, `shared/application/pagination`,
`shared/application/ports/out`) e os componentes globais em `config/` (`SpringTransactionAdapter`,
`GlobalExceptionHandler`, `GlobalGrpcExceptionHandler`, `OpenApiConfig`).

**Critérios de aceitação:**

- [x] `shared/` não possui nenhuma dependência externa além da stdlib Java/Kotlin
- [x] `GlobalExceptionHandler` mapeia `DomainException` para RFC 9457 `ProblemDetail` usando
  `HttpStatus.UNPROCESSABLE_CONTENT`
- [x] `GlobalGrpcExceptionHandler` implementa `GrpcExceptionHandler` mapeando `DomainException` para `io.grpc.Status` +
  `Metadata` trailers (`error-code`, `error-category`)

**Verificação:**

- [x] `.\gradlew.bat test --tests "com.example.demo_spring_grpc.architecture.HexagonalArchitectureTest"` passa

**Dependências:** Task 1

---

## Checkpoint: Fundação (após Tasks 1-2)

- [x] Geração Protobuf confirmada
- [x] `HexagonalArchitectureTest` verde

---

## Task 3: Core do Módulo `product` (`domain` + `application`) via TDD

**Descrição:** Escrever testes unitários puros primeiro (RED) e implementar `Product`, Value Objects (`ProductId`,
`Sku`, `Money`, `ProductCategory`), `ProductDomainEvent`, exceções de domínio e os 4 casos de uso (`Create`, `Get`,
`List`, `ReserveStock`) com Fakes em memória.

**Critérios de aceitação:**

- [x] Testes unitários de `ProductTest` e `ProductUseCasesTest` cobrem caminhos felizes e invariantes/erros
- [x] `UseCase`s não possuem anotações Spring nem `@Transactional`
- [x] Nenhuma importação de Protobuf ou framework em `product/domain` e `product/application`

**Verificação:**

- [x] 
  `.\gradlew.bat test --tests "com.example.demo_spring_grpc.product.*" --tests "com.example.demo_spring_grpc.architecture.HexagonalArchitectureTest"`
  passa

**Dependências:** Task 2

---

## Task 4: Adaptadores de `product` (Postgres, gRPC Server, REST Controller e BeanConfig)

**Descrição:** Implementar `ProductPostgresAdapter` (com `ProductEntity` e `@Version`), `ProductGrpcService` (Unary +
Server-Streaming), `ProductController` (REST com validação), `ProductBeanConfig` e slice test `ProductControllerTest`
(`@WebMvcTest`).

**Critérios de aceitação:**

- [x] `ProductGrpcService` expõe `createProduct`, `getProduct`, `reserveStock` e `streamProducts` sem importar nada de
  `domain`
- [x] `ProductController` expõe endpoints REST acionando as mesmas `InputPort`s
- [x] `ProductControllerTest` valida `201 Created`, `400 Bad Request` e `404 Not Found` (RFC 9457)

**Verificação:**

- [x] 
  `.\gradlew.bat test --tests "com.example.demo_spring_grpc.product.*" --tests "com.example.demo_spring_grpc.architecture.HexagonalArchitectureTest"`
  passa

**Dependências:** Task 3

---

## Checkpoint: Módulo `product` (após Tasks 3-4)

- [x] Testes unitários e `@WebMvcTest` de `product` verdes
- [x] `HexagonalArchitectureTest` verde

---

## Task 5: Módulo `order` Consumindo `product` via gRPC Client e Endurecimento do ArchUnit

**Descrição:** Implementar o módulo `order` completo via TDD (`Order`, `OrderMoney`, `CatalogProductSnapshot`,
`PlaceOrderUseCase`, `GetOrderUseCase`, `ProductCatalogGrpcAdapter` com deadline e tradução de `StatusRuntimeException`,
persistência Postgres, `OrderController`, `OrderGrpcClientProperties` e `OrderBeanConfig`) e remover
`.allowEmptyShould(true)` das regras críticas do `HexagonalArchitectureTest.kt`.

**Critérios de aceitação:**

- [x] `order` não importa nenhuma classe do pacote `product`
- [x] `ProductCatalogGrpcAdapter` aplica `withDeadlineAfter` e traduz códigos gRPC para exceções de domínio de `order`
- [x] `PlaceOrderUseCase` chama a porta gRPC fora da transação JDBC local
- [x] `.allowEmptyShould(true)` removido de `domainShouldBePure` e `applicationShouldOnlyDependOnDomainAndStdlib`

**Verificação:**

- [x] 
  `.\gradlew.bat test --tests "com.example.demo_spring_grpc.order.*" --tests "com.example.demo_spring_grpc.architecture.HexagonalArchitectureTest"`
  passa

**Dependências:** Task 4

---

## Task 6: Testes de Integração Reais (gRPC In-Process + Testcontainers PostgreSQL 18.4)

**Descrição:** Implementar `ProductGrpcAndOrderIntegrationTest` exercitando Unary RPC, Server-Streaming RPC, tratamento
de erros gRPC com trailers `Metadata` e fluxo ponta a ponta REST `POST /api/v1/orders` → gRPC Client → gRPC Server →
PostgreSQL 18.4.

**Critérios de aceitação:**

- [x] Unary RPC (`CreateProduct`, `GetProduct`) e Server-Streaming RPC (`StreamProducts`) validados contra PostgreSQL
  18.4 real
- [x] Erros `NOT_FOUND`, `ALREADY_EXISTS` e `FAILED_PRECONDITION` validados com trailer `error-code`
- [x] Fluxo REST → gRPC Client → gRPC Server atualiza estoque no banco e retorna `201 Created` (e
  `422 Unprocessable Content` quando estoque é insuficiente)

**Verificação:**

- [x] `.\gradlew.bat check` conclui com `BUILD SUCCESSFUL`

**Dependências:** Task 5

---

## Checkpoint: Integração Completa (após Tasks 5-6)

- [x] Suíte completa (`.\gradlew.bat check`) verde

---

## Task 7: Guia Didático `README.md`, Atualização de `ARCHITECTURE.md` e Revisão Final

**Descrição:** Produzir guia didático completo de gRPC em `pt-BR` no `README.md` (incluindo laboratório prático com
Bruno 4.2.1+ e Swagger UI), atualizar `ARCHITECTURE.md` para contemplar adaptadores gRPC e executar checagem final
(`Definition of Done` + `git status`).

**Critérios de aceitação:**

- [x] `README.md` cobre fundamentos de gRPC, HTTP/2, Protobuf `proto3`, comparativo REST vs gRPC, diagrama Mermaid
  Hexagonal, erros e passos práticos com Bruno e Swagger UI
- [x] `ARCHITECTURE.md` documenta `src/main/proto/`, `driver/grpc`, `driven/grpc` e `config/grpc`
- [x] `.\gradlew.bat check` passa após todas as alterações e workspace permanece sem commit automático

**Verificação:**

- [x] `.\gradlew.bat check`
- [x] `git status`

**Dependências:** Task 6

---

## Task 8: Separação da Documentação OpenAPI/Swagger em Interfaces de Contrato (`*OpenApi`)

**Descrição:** Extrair contratos HTTP e metadados OpenAPI/Swagger para interfaces em `<modulo>/driver/web/openapi/`
(`ProductOpenApi` e `OrderOpenApi`), manter `ProductController` e `OrderController` apenas com `@RestController` e
delegação para as `InputPort`s, anotar DTOs web com `@Schema` (`@field:Schema`), enriquecer `OpenApiConfig` com
`OpenApiCustomizer` para RFC 9457 (`ProblemDetail`) e validar slice tests + `/v3/api-docs` em integração.

**Critérios de aceitação:**

- [x] `ProductOpenApi` e `OrderOpenApi` em `driver/web/openapi/` concentram `@Tag`, `@RequestMapping`, verbos HTTP,
  `@Operation`, `@ApiResponses`, `@Parameter`, `@PathVariable`, `@RequestParam`, `@RequestBody` e `@Valid`
- [x] `ProductController` e `OrderController` implementam as interfaces contendo apenas `@RestController` e
  `override fun ...`
- [x] DTOs web (`CreateProductWebRequest`, `ProductWebResponse`, `PlaceOrderWebRequest`, `OrderWebResponse`) possuem
  `@Schema` / `@field:Schema`, mantendo `shared/application/pagination/PageResult.kt` puro
- [x] `OpenApiConfig` configura `servers`, descrições das `tags` e `OpenApiCustomizer` adicionando `errorCode`,
  `category`, `timestamp` e `fields` ao schema `ProblemDetail`
- [x] `ProductControllerTest`, `OrderControllerTest`, `HexagonalArchitectureTest` e `ProductGrpcAndOrderIntegrationTest`
  (`/v3/api-docs` e `/swagger-ui/index.html`) passam integralmente via `.\gradlew.bat check`

**Verificação:**

- [x] 
  `.\gradlew.bat test --tests "com.example.demo_spring_grpc.architecture.HexagonalArchitectureTest" --tests "com.example.demo_spring_grpc.product.driver.web.ProductControllerTest" --tests "com.example.demo_spring_grpc.order.driver.web.OrderControllerTest"`
- [x] `.\gradlew.bat check`

**Dependências:** Task 7

---

## Task 9: Renomear Projeto e Pacote Base para `kotlin-spring-grpc-template`

**Descrição:** Padronizar o repositório como template GitHub reutilizável (`kotlin-spring-grpc-template`), atualizando
nome do projeto, `spring.application.name`, pacote raiz (`com.example.kotlin_spring_grpc_template`), título OpenAPI e
referências documentais (preservando `com.example.contracts.product.v1` e
`docs/collection/bruno-collection/demo-spring-grpc.zip`).

**Critérios de aceitação:**

- [x] `settings.gradle.kts` e `application.yaml` usam `kotlin-spring-grpc-template`
- [x] Pacote raiz movido de `com.example.demo_spring_grpc` para `com.example.kotlin_spring_grpc_template`, com
  `KotlinSpringGrpcTemplateApplication` e classes de teste correspondentes
- [x] `HexagonalArchitectureTest.kt` alterado apenas na declaração `package` da linha 1; 29/29 regras continuam verdes
- [x] Documentação (`AGENTS.md`, `README.md`, `PERF.md`, `docs/`) alinhada ao novo nome e pacote

**Verificação:**

- [x] Nenhuma referência residual indevida a `demo_spring_grpc` ou `DemoSpringGrpc` em `src/`
- [x] `.\gradlew.bat check --rerun-tasks` conclui com `BUILD SUCCESSFUL`

**Dependências:** Task 8

---

## Task 10: Camada gRPC Stubs In-Process (`ProductCatalogGrpcAdapterTest` e `ProductGrpcServiceTest`)

**Descrição:** Criar testes isolados equivalentes ao WireMock para as fronteiras gRPC (cliente e servidor) usando
`io.grpc.inprocess.InProcessServerBuilder` / `InProcessChannelBuilder`, sem subir contexto Spring nem Docker.

**Critérios de aceitação:**

- [x] `ProductCatalogGrpcAdapterTest` (7 testes) cobre sucesso no mapeamento `CatalogProductSnapshot`, `NOT_FOUND`,
  `FAILED_PRECONDITION`, `INVALID_ARGUMENT`, `DEADLINE_EXCEEDED`, `UNAVAILABLE` e `ABORTED`/`INTERNAL`
- [x] `ProductGrpcServiceTest` (6 testes) cobre Unary RPCs, Server-Streaming com `maxResults` padrão/teto, validação
  UUID e tradução via `GlobalGrpcExceptionHandler` real (`Status` + trailers `Metadata`)

**Verificação:**

- [x] 
  `.\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.order.driven.grpc.*" --tests "com.example.kotlin_spring_grpc_template.product.driver.grpc.*" --tests "com.example.kotlin_spring_grpc_template.architecture.HexagonalArchitectureTest" --rerun-tasks`
  passa

**Dependências:** Task 9

---

## Task 11: Migrar Web Slices (`@WebMvcTest`) para `MockMvcTester` e Completar Erros RFC 9457

**Descrição:** Modernizar `ProductControllerTest` e `OrderControllerTest` para `MockMvcTester` com AssertJ fluente e
cobrir os códigos de erro RFC 9457 restantes documentados nas interfaces `*OpenApi`.

**Critérios de aceitação:**

- [x] `ProductControllerTest` migrado para `MockMvcTester` (7 testes), incluindo `409 Conflict` (`DUPLICATE_SKU`) e
  `400 Bad Request` para `size=101`
- [x] `OrderControllerTest` migrado para `MockMvcTester` (6 testes), incluindo `422 Unprocessable Content`
  (`ORDER_INSUFFICIENT_STOCK`) e `503 Service Unavailable` (`CATALOG_SERVICE_UNAVAILABLE`)

**Verificação:**

- [x] 
  `.\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.product.driver.web.*" --tests "com.example.kotlin_spring_grpc_template.order.driver.web.*" --rerun-tasks`
  passa

**Dependências:** Task 10

---

## Checkpoint: Marco 1 (após Tasks 9–11)

- [x] Projeto renomeado e `.\gradlew.bat check` verde
- [x] 13 testes gRPC In-Process (`ProductCatalogGrpcAdapterTest` + `ProductGrpcServiceTest`) passando
- [x] 13 testes `@WebMvcTest` com `MockMvcTester` passando

---

## Task 12: Slices de Persistência `@DataJpaTest` (`ProductPostgresAdapterTest` e `OrderPostgresAdapterTest`)

**Descrição:** Validar isoladamente os adaptadores de persistência PostgreSQL contra PostgreSQL 18.4 real
(Testcontainers + Flyway) usando `@DataJpaTest` e `@AutoConfigureTestDatabase(replace = NONE)`, sem subir Web MVC nem
gRPC.

**Critérios de aceitação:**

- [x] `ProductPostgresAdapterTest` valida `create` + `DUPLICATE_SKU`, `findById`, `findAll` com paginação/ordem
  `(createdAt, id)`, `findSlice` sem `COUNT(*)` e `reserveStock` atômico (sucesso, saldo insuficiente, produto
  inexistente e concorrência real)
- [x] `OrderPostgresAdapterTest` valida `save` e `findById` de pedido confirmado em PostgreSQL 18.4

**Verificação:**

- [x] 
  `.\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.product.driven.postgres.*" --tests "com.example.kotlin_spring_grpc_template.order.driven.postgres.*" --rerun-tasks`
  passa

**Dependências:** Task 11

---

## Task 13: Teste E2E Real sobre Rede TCP / HTTP/2 (`OrderAndCatalogE2EIT`)

**Descrição:** Adicionar teste E2E real no topo da pirâmide com `@SpringBootTest(RANDOM_PORT)` e servidor gRPC
Netty/HTTP/2 em porta efêmera (`spring.grpc.server.port=0`), **sem** `@AutoConfigureTestGrpcTransport`, exercitando
comunicação HTTP + gRPC real sobre TCP localhost.

**Critérios de aceitação:**

- [x] Fluxo completo HTTP real (`java.net.http.HttpClient`) -> `OrderController` -> `ProductCatalogGrpcAdapter` (canal
  gRPC TCP/HTTP/2 real) -> `ProductGrpcService` -> PostgreSQL 18.4 -> `GET /api/v1/orders/{id}`
- [x] Valida também erro de negócio real via HTTP/2 (`422 ORDER_INSUFFICIENT_STOCK`) e sondagem direta de
  `grpc.health.v1.Health` + `grpc.reflection.v1.ServerReflection` na porta gRPC efêmera

**Verificação:**

- [x] `.\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.e2e.*" --rerun-tasks` passa

**Dependências:** Task 12

---

## Task 14: Documentação da Pirâmide, Revisão Multi-Eixo e Validação Final

**Descrição:** Atualizar a seção de pirâmide de testes em `docs/padroes/padroes-kotlin-spring-boot-4-e-grpc.md` e
`README.md`, conduzir revisão multi-eixo (`code-review-and-quality`) e executar `.\gradlew.bat check --rerun-tasks`.

**Critérios de aceitação:**

- [x] Documentação reflete todas as camadas da pirâmide (Unitários, Web Slices `MockMvcTester`, gRPC Stubs In-Process,
  Slices `@DataJpaTest`, ArchUnit, ITs/Guardrails e E2E HTTP/2 real)
- [x] `.\gradlew.bat check --rerun-tasks` conclui com `BUILD SUCCESSFUL` e zero falhas/erros

**Verificação:**

- [x] `.\gradlew.bat check --rerun-tasks`
- [x] `git status --short`

**Dependências:** Task 13

---

## Task 15: Endurecimento de `shared/`, Domínio e Casos de Uso (`product` e `order`)

**Descrição:** Corrigir validação ISO-4217 ASCII em `Money`/`OrderMoney`, prevenir caracteres de controle (`\u0000`,
CRLF), aplicar limites superiores de paginação (`PageQuery` contra overflow `Int` e `OFFSET` profundo), estoque/preço
monetário e `OrderAmountOverflowException`, extrair `PageResult.map` e validar `quantity` no `PlaceOrderUseCase` antes
de acionar I/O gRPC.

**Critérios de aceitação:**

- [x] `PageQuery` limita `page` (`0..10_000`), `size` (`1..100`) e `offset` (`<= 100_000`); `PageResult.map` mantém
  `shared/` 100% puro
- [x] `Money` e `OrderMoney` exigem `^[A-Z]{3}$` e `OrderMoney * quantity` traduz `ArithmeticException` para
  `OrderAmountOverflowException` (`ORDER_AMOUNT_OVERFLOW`)
- [x] `Product`, `Sku`, `ProductCategory`, `InvalidProductCategoryException`, `CatalogProductSnapshot`, `Order`,
  `ReserveStockUseCase` e `PlaceOrderUseCase` bloqueiam caracteres de controle, payloads extremos e quantidades fora de
  faixa
- [x] `ProductTest`, `OrderTest`, `ProductUseCasesTest` e `PlaceOrderUseCaseTest` comprovam invariantes (inclusive
  execução de `ProductCatalogPort` fora de `TransactionPort`)

**Verificação:**

- [x] Testes unitários de domínio, aplicação e `HexagonalArchitectureTest` passaram (`BUILD SUCCESSFUL`)

**Dependências:** Task 14

---

## Task 16: Endurecimento gRPC (Servidor, Cliente, Mapper e `GlobalGrpcExceptionHandler`)

**Descrição:** Preservar `StatusException`/`StatusRuntimeException` (evitando converter `CANCELLED` em `INTERNAL`),
sanitizar/truncar descrições e logs antes de headers HTTP/2, eliminar fallback silencioso em
`ProductGrpcMapper.toCategoryProto()`, tratar `Context.current().isCancelled` em `streamProducts`, validar `@Validated`
em `OrderGrpcClientProperties` e blindar `ProductCatalogGrpcAdapter` / `OrderCatalogGrpcMapper` contra respostas
upstream inválidas ou divergentes.

**Critérios de aceitação:**

- [x] `ProductGrpcService` valida UUID/comandos antes de logar e interrompe `streamProducts` em cancelamento de contexto
- [x] `ProductCatalogGrpcAdapter` valida `deadlineMs`, confronta `expectedProductId`, evita overflow pós-reserva e converte
  resposta remota inválida para `CatalogServiceUnavailableException` (`503`)
- [x] `GlobalGrpcExceptionHandlerTest` (novo), `ProductGrpcServiceTest` e `ProductCatalogGrpcAdapterTest` cobrem toda a
  matriz de categorias e bordas

**Verificação:**

- [x] Suítes `config.grpc.*`, `product.driver.grpc.*`, `order.driven.grpc.*` e `HexagonalArchitectureTest` passaram

**Dependências:** Task 15

---

## Task 17: Endurecimento HTTP, RFC 9457, OpenAPI, DTOs e `application-prod.yaml`

**Descrição:** Evoluir `GlobalExceptionHandler` para estender `ResponseEntityExceptionHandler` (cobrindo `INVALID_PARAMETER`,
`MALFORMED_REQUEST`, `MISSING_PARAMETER`, `ErrorResponse`, `INTERNAL_ERROR` e agrupamento determinístico de `fields`),
adicionar filtros globais `HttpSecurityHeadersFilter` e `RequestBodySizeLimitFilter` (`413 CONTENT_TOO_LARGE` incluindo
stream chunked), reforçar DTOs Web, desacoplar `OpenApiConfig` das tags dos exemplos e criar `application-prod.yaml`.

**Critérios de aceitação:**

- [x] `GlobalExceptionHandler` entrega RFC 9457 (`application/problem+json`) consistente sem vazar detalhes internos
- [x] `HttpSecurityHeadersFilter` e `RequestBodySizeLimitFilter` (com `@param:Value` compatível com `noFieldInjection`)
  protegem respostas e payloads acima de 64 KiB
- [x] `OpenApiConfig` usa `Server().url("/")` e delega `@Tag` às interfaces `*OpenApi`
- [x] `WebHardeningTest` (novo), `ProductControllerTest` e `OrderControllerTest` verdes

**Verificação:**

- [x] Suítes `product.driver.web.*`, `order.driver.web.*`, `config.web.*` e `HexagonalArchitectureTest` passaram

**Dependências:** Task 16

---

## Task 18: Persistência, Transações, Guardrails SQL e E2E HTTP/2

**Descrição:** Reforçar `ProductJpaRepository.reserveStockAtomically` (`AND :quantity > 0`) e `ProductPostgresAdapter`,
expandir `ProductPostgresAdapterTest` (concorrência no limite do estoque, PK vs SKU único e `findSlice` fora de ordem),
criar `SpringTransactionAdapterTest`, extrair `SqlCaptureTestConfig.kt`, adicionar guardrail contra overselling em
`PerformanceGuardTest` e ampliar `ProductGrpcAndOrderIntegrationTest` + `OrderAndCatalogE2EIT`.

**Critérios de aceitação:**

- [x] `SpringTransactionAdapterTest` comprova commit e rollback reais em PostgreSQL 18.4
- [x] `PerformanceGuardTest` confirma orçamento exato de SQLs e `0` falhas/overselling com 16 VTs para estoque `5`
- [x] `ProductGrpcAndOrderIntegrationTest` valida `404 CATALOG_PRODUCT_NOT_FOUND`, `400 INVALID_PARAMETER`, `413`,
  cabeçalhos de segurança e todas as entradas `ErrorCategory` em `/v3/api-docs`
- [x] `OrderAndCatalogE2EIT` valida HTTP + gRPC HTTP/2 real com deadlines por chamada, trailers e cabeçalhos

**Verificação:**

- [x] `.\gradlew.bat check --rerun-tasks` verde

**Dependências:** Task 17

---

## Task 19: Polimento Pós-Revisão, Atualização Documental e Verificação Final

**Descrição:** Aplicar extração de helper e sanitização segura de URI/logs em `GlobalExceptionHandler`,
`RequestBodySizeLimitFilter`, `GlobalGrpcExceptionHandler` e `ProductCatalogGrpcAdapter`, atualizar `docs/` e `README.md`
com novos contratos e contagem exata de testes e validar o conjunto final com `.\gradlew.bat check --rerun-tasks`.

**Critérios de aceitação:**

- [x] Documentação (`docs/endpoints/rest-api.md`, `docs/endpoints/grpc-product-catalog.md`, `ADR-005`,
  `padroes-kotlin-spring-boot-4-e-grpc.md`, `template-bootstrap.md`, `README.md`) sincronizada
- [x] `.\gradlew.bat check --rerun-tasks` concluído com `18` suítes ativas (`123` testes ativos, `0` falhas/erros) +
  `4` benchmarks sob demanda e `32/32` regras ArchUnit
- [x] Nenhum commit/push executado e arquivos protegidos (`build.gradle.kts`, `V1`/`V2`, `HexagonalArchitectureTest.kt`,
  `TestcontainersConfiguration.kt`) preservados

**Verificação:**

- [x] `.\gradlew.bat check --rerun-tasks`
- [x] `git status --short` e `git diff --stat`

**Dependências:** Task 18

---

## Task 20: Segurança Local (`compose.yaml`), Consolidação da Migration `V1` e Regra ArchUnit Genérica

**Descrição:** Restringir bind do PostgreSQL local para `127.0.0.1:5432:5432` em `compose.yaml`, consolidar os índices
compostos na migration `V1__create_products_and_orders.sql` (removendo `V2__add_products_listing_indexes.sql`) e
incluir `"..contracts.."` na regra `nonGrpcAdaptersShouldNotDependOnGrpcOrProtobuf` em `HexagonalArchitectureTest.kt`
sem acoplar a nomes de domínio específicos.

**Critérios de aceitação:**

- [x] `compose.yaml` expõe `127.0.0.1:5432:5432`
- [x] `V1__create_products_and_orders.sql` contém os índices compostos de exemplo e `V2` foi removida
- [x] `HexagonalArchitectureTest.kt` bloqueia `"..contracts.."` em `..driver.web..` e `..driven.postgres..` e mantém
  32/32 regras verdes

**Dependências:** Task 19

---

## Task 21: Exemplo de Resiliência com Circuit Breaker (`Resilience4j`) no Cliente gRPC

**Descrição:** Integrar `spring-cloud-starter-circuitbreaker-resilience4j` ao adaptador cliente gRPC do módulo `order`
(`ProductCatalogGrpcAdapter` + `OrderBeanConfig` + `application.yaml`) com `disable-thread-pool: true` e
`disable-time-limiter: true`, contabilizando apenas falhas de infraestrutura e ignorando erros de negócio/validação.

**Critérios de aceitação:**

- [x] `ProductCatalogGrpcAdapter` executa via `CircuitBreaker.run(...)` com fallback explícito traduzindo
  `CallNotPermittedException` para `CatalogServiceUnavailableException` (`503`)
- [x] `ProductCatalogGrpcAdapterTest` comprova abertura do circuito após falhas de infraestrutura (*fail-fast* sem
  acionar o servidor) e manutenção do circuito fechado em erros de negócio/validação
- [x] `ProductGrpcAndOrderIntegrationTest` valida binding real do `CircuitBreakerRegistry` e flags `disableThreadPool` /
  `disableTimeLimiter`

**Dependências:** Task 20

---

## Task 22: Adaptação do Template para PRD / Design Doc / Feature / IA e Commits Atômicos

**Descrição:** Adaptar `AGENTS.md` com protocolo de entrada Dia 0 vs. Dia 1+, criar `docs/fluxo-demandas-e-features.md`,
atualizar `docs/template-bootstrap.md` (convenção `V1` exemplo -> `V2` drop -> `V3` domínio real e nota para Claude Code
com `AGENTS.md` único), sincronizar `ADR-003`, padrões, arquitetura e `README.md`, validar o build completo e gerar
commits atômicos locais sem `git push`.

**Critérios de aceitação:**

- [x] `AGENTS.md`, `docs/template-bootstrap.md`, `docs/fluxo-demandas-e-features.md` e `README.md` cobrem Antigravity,
  OpenAI Codex, Cursor e Claude Code (com `AGENTS.md` único)
- [x] `.\gradlew.bat check --rerun-tasks` conclui com `18` suítes ativas (`126` testes ativos, `0` falhas/erros) + `4`
  benchmarks sob demanda e `32/32` regras ArchUnit
- [x] Commits atômicos locais realizados seguindo `docs/padroes/padroes-de-commit.md` sem `git push`

**Dependências:** Task 21

---

## Task 23: Hardening do `HexagonalArchitectureTest` e Alinhamento Documental

**Descrição:** Restringir a *whitelist* `java..` no Core (`domain`, `application` e `shared`) para pacotes seguros da
stdlib (`java.lang..`, `java.util..`, `java.time..`, `java.math..` e marcadores `Serializable`/`Serial`), corrigir o
comentário da Regra 3 sobre exceções inter-módulo, relaxar `messagingPublishersShouldFollowNaming` para suportar relay de
Transactional Outbox sem forçar `ports.out.messaging`, e sincronizar `TEMPLATE_HEXA_ARCHITECTURE.md`,
`visao-geral-hexagonal.md`, `template-bootstrap.md` e `docs/README.md` com Spring Boot 4.x+ e o estado real do código.

**Critérios de aceitação:**

- [x] `HexagonalArchitectureTest.kt` restringe `java..` no Core, corrige comentário de exceção na Regra 3 e renomeia
  `messagingPublishersShouldFollowNaming`
- [x] `TEMPLATE_HEXA_ARCHITECTURE.md` atualizado (variantes de comunicação, erros e resiliência, Outbox/Inbox, proibição
  de I/O remoto em `TransactionPort`, `application.yaml`, plugins JPA/Kotlin, regras ArchUnit sem Boot 3.x e seção de
  testes/checklist alinhados)
- [x] `visao-geral-hexagonal.md`, `template-bootstrap.md` e `docs/README.md` sem contagem fixa de regras e com item 1
  de contenção corrigido
- [x] `.\gradlew.bat check` passa integralmente

**Dependências:** Task 22

---

## Task 24: Containerização, CI/CD Multi-Ambiente e Governança de Branches (`main` / `development`)

**Descrição:** Adicionar `Dockerfile` multi-stage (Java 25 + camadas Spring Boot 4.2), `.dockerignore`,
`.github/deploy-modules.json`, `.github/dependabot.yml` e 5 workflows em `.github/workflows/` (`ci.yml` com
`PR Lineage Guard`, `staging-cd.yml`, `reset-development.yml`, `deploy-production.yml` e `pr-branch-cleanup.yml`), além
de documentar o fluxo em `docs/ci-cd-e-branches.md` e configurar branch `development`, Environments e Rulesets no
repositório `wallanpsantos/kotlin-spring-grpc-template`.

**Critérios de aceitação:**

- [x] `Dockerfile`, `.dockerignore`, `.github/deploy-modules.json`, `.github/dependabot.yml` e os 5 workflows criados
- [x] `docs/ci-cd-e-branches.md` criado e `AGENTS.md`, `docs/README.md`, `docs/template-bootstrap.md` e
  `TEMPLATE_HEXA_ARCHITECTURE.md` atualizados
- [x] Repositório GitHub configurado com `development` (`X-Staging-Ephemeral: true`), `delete_branch_on_merge=false`,
  Environments `staging` e `production` e Rulesets `protect-main` e `protect-development`
- [x] Script de resolução de módulos (`.github/deploy-modules.json`), `docker build` e `.\gradlew.bat check` validados

**Dependências:** Task 23
