# Padrões de Código e Testes — Kotlin 2.4, Spring Boot 4.2 e gRPC

Guia prático baseado nos padrões reais aplicados neste repositório e fiscalizados pelo `HexagonalArchitectureTest`.

---

## 1. Domínio Puro e Value Objects em Kotlin 2.4

- **Campo único:** `@JvmInline value class` com validação em `init { require(...) }`.
- **Múltiplos campos:** `data class` imutável com validação em `init { require(...) }`.
- **Mensagens de erro e logs:** sempre em `pt-BR`.

Exemplo real (`product/domain/valueobjects/Sku.kt`):

```kotlin
@JvmInline
value class Sku(val value: String) {
    init {
        require(value.isNotBlank()) { "O SKU do produto não pode estar em branco." }
        require(SKU_REGEX.matches(value)) {
            "O SKU '$value' é inválido. Utilize entre 3 e 64 caracteres alfanuméricos maiúsculos ou hífen."
        }
    }

    companion object {
        private val SKU_REGEX = Regex("^[A-Z0-9-]{3,64}$")

        fun of(raw: String): Sku = Sku(raw.trim().uppercase())
    }
}
```

- **Exceções de domínio:** sempre em `..domain.exceptions..`, terminando em `Exception` e estendendo
  `shared.domain.DomainException`. Nunca lançar `RuntimeException`, `Exception`, `Throwable` ou `Error` diretamente.

---

## 2. Casos de Uso, Wiring e Isolamento de Properties

- `*UseCase` nunca leva `@Service`, `@Component` ou `@Transactional`.
- Demarcação transacional acontece via `TransactionPort` (injetado pelo `*BeanConfig`).
- Classes `@ConfigurationProperties` vivem em `<modulo>/config/properties/` (registradas via
  `@ConfigurationPropertiesScan` em `KotlinSpringGrpcTemplateApplication`), usam `@Validated` quando aplicável e são
  injetadas apenas em `<modulo>/config/beans/`, repassando valores primitivos/simples ao construtor do adaptador.
- Quando um bean global em `config/` precisar injetar uma propriedade com `@Value` no construtor primário Kotlin,
  utilize **`@param:Value(...)`** em vez de `@Value(...)` para evitar geração de anotação no *backing field* (rejeitada
  pela regra `noFieldInjection` do `HexagonalArchitectureTest`).
- Para produção, o perfil dedicado **`src/main/resources/application-prod.yaml`** desabilita Swagger UI e gRPC Server
  Reflection, restringe o Actuator a `/actuator/health`, reduz o sampling de tracing para `0.1` e documenta os hooks de
  SSL Bundle para TLS/mTLS gRPC.

Exemplo real (`order/config/beans/OrderBeanConfig.kt`):

```kotlin
@Bean
fun productCatalogBlockingStub(
    channels: GrpcChannelFactory,
    properties: OrderGrpcClientProperties,
): ProductCatalogServiceGrpc.ProductCatalogServiceBlockingStub =
    ProductCatalogServiceGrpc.newBlockingStub(channels.createChannel(properties.channelName))

@Bean
fun productCatalogPort(
    blockingStub: ProductCatalogServiceGrpc.ProductCatalogServiceBlockingStub,
    properties: OrderGrpcClientProperties,
    circuitBreakerFactory: CircuitBreakerFactory<*, *>,
): ProductCatalogPort = ProductCatalogGrpcAdapter(
    blockingStub = blockingStub,
    deadlineMs = properties.deadlineMs,
    circuitBreaker = circuitBreakerFactory.create(properties.channelName),
)
```

---

## 3. Regras de Símbolos Top-Level e Mappers

- **Apenas arquivos `*Mapper.kt` dentro de pacotes `..mappers..`** devem declarar funções de extensão *top-level* (o
  compilador Kotlin gera `*MapperKt`, aceito pela regra `mappersShouldFollowNamingForJavaAndKotlin`).
- **Em todos os demais pacotes** (`usecases`, `controllers`, `adapters`, `services`, `exceptions`, etc.), declare
  `Logger` e constantes dentro de `private companion object` para evitar geração de classes `*Kt` que violam as regras
  de sufixo do ArchUnit.

```kotlin
private companion object {
    private val log = LoggerFactory.getLogger(ProductGrpcService::class.java)
}
```

---

## 4. Entidades JPA em Kotlin com Hibernate 7 (Spring Boot 4.2)

- Sempre `class` comum mutável (nunca `data class`, bloqueada por `notBeKotlinDataClass()` no ArchUnit).
- Sufixo obrigatório `*Entity` e localização restrita a `..driven..`.
- Bloco `allOpen` ativo em `build.gradle.kts` para `@Entity`, `@MappedSuperclass` e `@Embeddable`.
- Como o `@Id` UUID é gerado no domínio antes da persistência, `@Version var version: Long? = null` garante que `isNew`
  do Spring Data JPA identifique entidades novas para emitir `1 INSERT` direto em `create(...)` (sem `SELECT` prévio).
- Na reserva de estoque, `reserveStock(...)` delega para `reserveStockAtomically(...)` (`UPDATE ... RETURNING` em query
  nativa), eliminando *read-modify-write* e evitando falhas de *optimistic locking* sob alta contenção concorrente.

Exemplo real (`product/driven/postgres/adapters/ProductPostgresAdapter.kt` e `ProductJpaRepository.kt`):

```kotlin
override fun create(product: Product): Product {
    try {
        return jpaRepository.saveAndFlush(product.toNewEntity()).toDomain()
    } catch (exception: DataIntegrityViolationException) {
        if (isDuplicateSkuViolation(exception)) {
            throw DuplicateSkuException(product.sku.value)
        }
        throw exception
    }
}

override fun reserveStock(id: ProductId, quantity: Int): Product? =
    jpaRepository.reserveStockAtomically(id.value, quantity)?.toDomain()
```

```sql
UPDATE products
SET stock_quantity = stock_quantity - :quantity,
    version = version + 1
WHERE id = :productId
  AND stock_quantity >= :quantity
RETURNING id, sku, name, category, price_in_cents, currency, stock_quantity, created_at, version
```

---

## 5. Adaptadores gRPC (Servidor e Cliente)

- **Servidor (`product/driver/grpc/services/ProductGrpcService.kt`):**
    - Estende `ProductCatalogServiceGrpc.ProductCatalogServiceImplBase()` e usa `@Service`.
    - Não importa nada de `..domain..` (apenas `ports/in`, `pagination` e `com.example.contracts.product.v1`).
    - Deixa `DomainException` e `IllegalArgumentException` propagarem para o `GlobalGrpcExceptionHandler` (sem
      `try/catch` manual repetitivo).
- **Cliente (`order/driven/grpc/adapters/ProductCatalogGrpcAdapter.kt`):**
    - Toda chamada usa `.withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)`.
    - Captura `StatusRuntimeException` na fronteira e traduz `Status.Code` para exceções de domínio do módulo
      consumidor.

### Resiliência em Clientes gRPC (`Resilience4j` + Virtual Threads)

O template inclui `spring-cloud-starter-circuitbreaker-resilience4j` configurado em `application.yaml` e injetado pelo
`*BeanConfig` para proteger chamadas gRPC externas sem interferir em Virtual Threads nem no deadline por chamada:

- `spring.cloud.circuitbreaker.resilience4j.disable-thread-pool: true` e `disable-time-limiter: true` mantêm a execução
  na Virtual Thread chamadora e delegam o timeout ao `.withDeadlineAfter(...)`.
- `record-exceptions` contabiliza apenas falhas de infraestrutura (`CatalogServiceUnavailableException`);
  `ignore-exceptions` impede que erros de negócio (`NOT_FOUND`, `FAILED_PRECONDITION`, `INVALID_ARGUMENT`) abram o
  circuito.
- O fallback explícito de `CircuitBreaker.run(...)` traduz `CallNotPermittedException` para
  `CatalogServiceUnavailableException` (`HTTP 503`) e preserva `DomainException`/`IllegalArgumentException`.

```yaml
spring:
  cloud:
    circuitbreaker:
      resilience4j:
        disable-thread-pool: true
        disable-time-limiter: true

resilience4j:
  circuitbreaker:
    instances:
      product-catalog:
        sliding-window-type: COUNT_BASED
        sliding-window-size: 10
        minimum-number-of-calls: 5
        failure-rate-threshold: 50
        wait-duration-in-open-state: 10s
        permitted-number-of-calls-in-half-open-state: 3
        record-exceptions:
          - com.example.kotlin_spring_grpc_template.order.domain.exceptions.CatalogServiceUnavailableException
        ignore-exceptions:
          - com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderCatalogProductNotFoundException
          - com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderInsufficientStockException
          - java.lang.IllegalArgumentException
```

```kotlin
circuitBreaker.run(
    { executeReserveStock(productId, quantity) },
    { throwable -> handleCircuitBreakerFailure(productId, throwable) },
)
```

---

## 6. Pacotes Modularizados e Propriedades do Spring Boot 4.2 e Spring Framework 7

| Recurso                                 | Starter / Dependência                        | Pacote / API / Propriedade correta no Spring Boot 4.2                                                |
|:----------------------------------------|:---------------------------------------------|:-----------------------------------------------------------------------------------------------------|
| `@WebMvcTest` / `@AutoConfigureMockMvc` | `spring-boot-starter-webmvc-test`            | `org.springframework.boot.webmvc.test.autoconfigure.*`                                               |
| `MockMvcTester`                         | `spring-boot-starter-webmvc-test`            | `org.springframework.test.web.servlet.assertj.MockMvcTester`                                         |
| HTTP `413`                              | Spring Framework 7                           | `HttpStatus.CONTENT_TOO_LARGE` (não usar `PAYLOAD_TOO_LARGE`)                                        |
| `@DataJpaTest`                          | `spring-boot-starter-data-jpa-test`          | `org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest`                                   |
| `@AutoConfigureTestGrpcTransport`       | `spring-boot-starter-grpc-server-test`       | `org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport`                    |
| `@LocalGrpcServerPort`                  | `spring-boot-starter-grpc-server-test`       | `org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort`                               |
| `GrpcChannelFactory`                    | `spring-boot-starter-grpc-client`            | `org.springframework.grpc.client.GrpcChannelFactory`                                                 |
| Canal nomeado gRPC                      | `spring-boot-starter-grpc-client`            | `spring.grpc.client.channel.<nome>.target` (singular `channel` e `target`, sem `channels.*.address`) |
| `GrpcExceptionHandler`                  | `spring-boot-starter-grpc-server`            | `org.springframework.grpc.server.exception.GrpcExceptionHandler`                                     |
| Jackson 3 `ObjectMapper`                | `tools.jackson.module:jackson-module-kotlin` | `tools.jackson.databind.ObjectMapper`                                                                |
| HTTP 422                                | Spring Framework 7                           | `HttpStatus.UNPROCESSABLE_CONTENT` (não usar `UNPROCESSABLE_ENTITY`)                                 |
| ArchUnit JUnit 6                        | `com.tngtech.archunit:archunit-junit6:1.5.1` | `com.tngtech.archunit.junit.*`                                                                       |

---

## 7. Padrão de Testes (Pirâmide)

A estratégia de qualidade do template define **7 camadas reutilizáveis** para qualquer Bounded Context (`<modulo>`), sem
acoplar o padrão aos módulos de exemplo `product` e `order`:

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

| Camada                                 | Convenção em `src/test`                          | Padrão adotado e escopo                                                                                                                                                                                         | Referência no quickstart                                                                         |
|:---------------------------------------|:-------------------------------------------------|:----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:-------------------------------------------------------------------------------------------------|
| **Unitários (Domínio & Aplicação)**    | `<modulo>/domain/`, `<modulo>/application/`      | Kotlin/JUnit 6 puros sem Spring, testando agregados, VOs, políticas e Use Cases com **Fakes em memória** (`RepositoryPort`, `TransactionPort`)                                                                  | `ProductTest`, `OrderTest`, `ProductUseCasesTest`, `PlaceOrderUseCaseTest`                       |
| **Web Slices**                         | `<modulo>/driver/web/` e `config/web/`           | `@WebMvcTest` + **`MockMvcTester`** fluente (AssertJ) + Fakes das `InputPort`s + `GlobalExceptionHandler` (matriz RFC 9457) + filtros de hardening HTTP | `ProductControllerTest`, `OrderControllerTest`, `WebHardeningTest`                               |
| **gRPC Stubs In-Process**              | `<modulo>/driver/grpc/`, `<modulo>/driven/grpc/` e `config/grpc/` | `InProcessServerBuilder` / `InProcessChannelBuilder` (equivalente ao WireMock para gRPC), validando servidor + `GlobalGrpcExceptionHandler` e cliente (`DEADLINE_EXCEEDED`, `Status`, mapeamento) | `ProductGrpcServiceTest`, `ProductCatalogGrpcAdapterTest`, `GlobalGrpcExceptionHandlerTest`      |
| **Slices de Persistência**             | `<modulo>/driven/postgres/` e `config/database/` | `@DataJpaTest` + `@AutoConfigureTestDatabase(replace = NONE)` + Testcontainers `postgres:18.4` + Flyway (constraints, queries nativas, paginação e rollback transacional) | `ProductPostgresAdapterTest`, `OrderPostgresAdapterTest`, `SpringTransactionAdapterTest`         |
| **Governança Arquitetural**            | `architecture/`                                  | `HexagonalArchitectureTest` (ArchUnit JUnit 6, sem `allowEmptyShould` nas regras críticas do Core)                                                                                                              | `HexagonalArchitectureTest`                                                                      |
| **Integração In-Process & Guardrails** | `integration/`, `performance/`, raiz             | `@SpringBootTest` + `@AutoConfigureMockMvc` + `@AutoConfigureTestGrpcTransport` + `StatementInspector` (orçamentos SQL e ausência de N+1/overselling) + benchmarks sob demanda (`PERF_BENCHMARK=true`)           | `ProductGrpcAndOrderIntegrationTest`, `PerformanceGuardTest`, `PerformanceBaselineBenchmarkTest` |
| **E2E Real TCP/HTTP/2**                | `e2e/`                                           | `@SpringBootTest(RANDOM_PORT)` + `@LocalGrpcServerPort` (sem `@AutoConfigureTestGrpcTransport`), exercitando `HttpClient` → HTTP → Netty gRPC HTTP/2 → PostgreSQL, `grpc.health.v1.Health` e `ServerReflection` | `OrderAndCatalogE2EIT`                                                                           |

> **Nota sobre os exemplos:** os módulos `product` e `order` servem apenas como referência prática neste repositório
> (atualmente cobertos por **18 suítes ativas totalizando 126 testes** em `.\gradlew.bat check`, além de **4 benchmarks
> sob demanda** em `PERF.md`). Ao derivar um novo serviço, substitua-os pelos seus Bounded Contexts seguindo exatamente
> as mesmas convenções da tabela acima.

---

## 8. Contratos OpenAPI / Swagger em Interfaces Separadas

Decisão registrada em [ADR-005](../decisoes/ADR-005-contratos-openapi-em-interfaces-separadas-das-controllers.md).

- **Localização e isolamento ArchUnit:** o `HexagonalArchitectureTest` exige que tudo dentro de
  `..driver.web.controllers..` seja `@RestController` terminado em `Controller`. Por isso, as interfaces de contrato
  HTTP + OpenAPI vivem em `<modulo>/driver/web/openapi/` (`ProductOpenApi`, `OrderOpenApi`), mantendo a controller limpa
  apenas com `@RestController`, construtor e `override fun ...`.
- **Mapeamentos e parâmetros explícitos na interface:** `@Tag`, `@RequestMapping`, `@PostMapping`/`@GetMapping`,
  `@Operation`, `@ApiResponses`, `@Parameter`, `@PathVariable("id")`, `@RequestParam("...", ...)` e
  `@Valid @RequestBody` ficam declarados na interface com nomes de parâmetros explícitos.
- **DTOs Web e paginação pura:** anote os DTOs de request/response em `driver/web/dto/` com `@Schema` na classe e
  `@field:Schema(...)` nas propriedades. Nunca adicione `@Schema` em `shared/application/pagination/PageResult.kt`, pois
  `shared/` deve permanecer 100% puro; em endpoints paginados, omita `content` no `@ApiResponse(responseCode = "200")`
  para o Springdoc inferir `PageResult<ProductWebResponse>` a partir da assinatura do método.
- **Erros RFC 9457 (`ProblemDetail`):** referencie `org.springframework.http.ProblemDetail` (`application/problem+json`)
  com `@ExampleObject` por endpoint e centralize os campos adicionais emitidos pelo `GlobalExceptionHandler`
  (`errorCode`, `category`, `timestamp`, `fields`) via `OpenApiCustomizer` em `config/openapi/OpenApiConfig.kt`.
