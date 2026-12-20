# Arquitetura do Projeto

Este repositório segue **Arquitetura Hexagonal (Ports & Adapters)** combinada com **DDD tático** e organização
**Package-by-Feature (`Component`)**, alinhada à **Explicit Architecture**
([artigo de 2017](https://herbertograca.com/2017/11/16/explicit-architecture-01-ddd-hexagonal-onion-clean-cqrs-how-i-put-it-all-together/)
e [artigo de 2018](https://herbertograca.com/2018/07/07/more-than-concentric-layers/) de Herberto Graca, ilustrados em
[explicit-architecture-onion.png](explicit-architecture-onion.png) e traduzidos para este projeto em
[visao-geral-hexagonal.md](visao-geral-hexagonal.md)). O template é agnóstico de linguagem na JVM e suporta projetos
**Java 21+**, **Kotlin 2.x** ou **híbridos** sobre Spring Boot 4.x+.

---

## 1. Fluxo e Responsabilidades

```text
Mundo Externo -> Driver -> application/ports/in -> UseCase -> Domain
                                                      |
Mundo Externo <- Driven <- application/ports/out <----+
```

| Camada / Pacote                     | Responsabilidade                                                                                                        | Spring / JPA? | Quem pode acessá-la                         |
|:------------------------------------|:------------------------------------------------------------------------------------------------------------------------|:--------------|:--------------------------------------------|
| **`shared/domain`**                 | Contratos base estáveis (`DomainEvent`, `DomainException`, `ErrorCategory`, `EntityId`)                                 | Não           | `domain`, `application`, `driven`, `config` |
| **`shared/application/pagination`** | Contratos puros de paginação (`PageQuery`, `PageResult`) sem Spring Data                                                | Não           | `application`, `driver`, `driven`           |
| **`shared/application/ports/out`**  | Portas transversais puras (`TransactionPort`)                                                                           | Não           | `application`, `config`                     |
| **`<modulo>/domain`**               | Entidades, Aggregate Roots, Value Objects, Domain Services, Events e Exceptions                                         | Não           | `application`, `driven`, `config`           |
| **`<modulo>/application`**          | Orquestração (`UseCase`) e contratos do hexágono (`ports/in`, `ports/out`)                                              | Não           | `driver`, `driven`, `config`                |
| **`<modulo>/driver`**               | Adaptadores de entrada (REST, gRPC Services, Kafka Consumers, Schedulers de negócio); traduz I/O para `ports/in`        | Sim           | Apenas `config`                             |
| **`<modulo>/driven`**               | Adaptadores de saída (Postgres, gRPC Clients, HTTP Clients, Kafka Producers); implementa `ports/out`                    | Sim           | Apenas `config`                             |
| **`<modulo>/config`**               | *Wiring* do módulo (`@Configuration` registrando UseCases/adapters e properties locais)                                 | Sim           | Ninguém (Spring escaneia)                   |
| **`config/` (raiz)**                | Infraestrutura global da aplicação (Security, DataSource, Kafka, OpenAPI, ExceptionHandler HTTP e GrpcExceptionHandler) | Sim           | Ninguém (Spring escaneia)                   |

### Onde colocar cada regra de negócio?

| Pergunta                                                                         | Se sim, coloque em...                    |
|:---------------------------------------------------------------------------------|:-----------------------------------------|
| Precisa consultar banco, fila ou API externa para decidir ou orquestrar o fluxo? | `application/usecases`                   |
| É regra pura de negócio que envolve múltiplas entidades ou agregados?            | `domain/services`                        |
| Depende apenas do estado e das invariantes do próprio objeto?                    | `domain/models` ou `domain/valueobjects` |

---

## 2. Estrutura de Diretórios

```text
/
├── .github/
│   ├── workflows/                                # CI/CD (CI, Lineage Guard, Staging, Reset dev, Deploy PRD, Cleanup)
│   ├── deploy-modules.json                       # Mapa de módulos e caminhos transversais para deploy seletivo em PRD
│   └── dependabot.yml                            # Atualização automática de dependências
├── Dockerfile                                    # Multi-stage (sempre 'D' maiúsculo)
├── compose.yaml                                  # Infra local (Postgres; opcionalmente Kafka, WireMock, etc.)
├── build.gradle.kts                              # Gradle Kotlin DSL (Java, Kotlin ou híbrido)
├── settings.gradle.kts
├── docs/arquitetura/TEMPLATE_HEXA_ARCHITECTURE.md
└── src/
    ├── main/
    │   ├── proto/                                # Contratos IDL Protocol Buffers (.proto) em pacote externo
    │   ├── {java|kotlin}/br/com/projeto/demo/
    │   │   ├── DemoApplication.{java|kt}         # @SpringBootApplication + @ConfigurationPropertiesScan
    │   │   ├── config/                           # Configuração global da aplicação (só depende de shared/)
    │   │   │   ├── security/                     # SecurityFilterChain, JWT, OAuth2, CORS
    │   │   │   ├── database/                     # DataSource, Flyway, SpringTransactionAdapter
    │   │   │   ├── kafka/                        # Factories, ErrorHandler e DLQ globais
    │   │   │   ├── web/                          # GlobalExceptionHandler (RFC 9457 ProblemDetail)
    │   │   │   ├── grpc/                         # GlobalGrpcExceptionHandler (io.grpc.Status + Metadata)
    │   │   │   ├── openapi/                      # Metadados OpenAPI/Swagger
    │   │   │   └── observability/                # Micrometer, tracing e logging estruturado
    │   │   ├── shared/                           # Kernel mínimo (100% puro, evitar virar "utils")
    │   │   │   ├── domain/                       # DomainEvent, DomainException, ErrorCategory, EntityId
    │   │   │   └── application/
    │   │   │       ├── pagination/               # PageQuery, PageResult (contratos puros de paginação)
    │   │   │       └── ports/out/                # TransactionPort (protegido contra acesso de driver/)
    │   │   └── product/                          # Exemplo de módulo / Bounded Context
    │   │       ├── domain/
    │   │       │   ├── models/                   # Entidades ricas e Aggregate Roots (Product)
    │   │       │   ├── valueobjects/             # Objetos imutáveis (Sku, Money)
    │   │       │   ├── exceptions/               # Exceções de negócio estendendo DomainException (*Exception)
    │   │       │   ├── services/                 # Domain Services (ProductDiscountService)
    │   │       │   └── events/                   # Domain Events imutáveis (ProductCreatedDomainEvent)
    │   │       ├── application/
    │   │       │   ├── usecases/                 # Implementam InputPort, sem @Service (*UseCase)
    │   │       │   └── ports/
    │   │       │       ├── in/                   # Interfaces (*InputPort)
    │   │       │       │   ├── commands/         # Contratos de escrita (*Command)
    │   │       │       │   ├── queries/          # Contratos de leitura (*Query)
    │   │       │       │   └── results/          # Contratos de saída (*Result)
    │   │       │       └── out/                  # Interfaces implementadas pelos drivens (*Port)
    │   │       │           ├── repository/       # Ex.: ProductRepositoryPort
    │   │       │           ├── integration/      # Ex.: TaxCalculationPort
    │   │       │           └── messaging/        # Ex.: ProductEventPublisherPort
    │   │       ├── driver/
    │   │       │   ├── web/                      # controllers/, dto/{request,response}/, mappers/, openapi/
    │   │       │   ├── grpc/                     # services/ (*GrpcService), mappers/
    │   │       │   ├── kafka/                    # consumers/ (*Consumer), dto/, mappers/
    │   │       │   └── scheduler/                # (Opcional) Jobs @Scheduled de negócio (*Scheduler)
    │   │       ├── driven/
    │   │       │   ├── postgres/                 # entities/, repositories/, adapters/, mappers/, outbox/
    │   │       │   ├── grpc/                     # adapters/ (*GrpcAdapter), mappers/
    │   │       │   ├── restclient/               # clients/ (@HttpExchange), dto/, adapters/, mappers/
    │   │       │   └── kafka/                    # publishers/ (*Publisher), dto/, mappers/
    │   │       └── config/                       # beans/ (ProductBeanConfig), properties/ (lidas apenas por beans/)
    │   └── resources/
    │       ├── application.yaml
    │       ├── application-local.yaml
    │       └── db/migration/                     # Migrations Flyway
    └── test/
        ├── {java|kotlin}/br/com/projeto/demo/
        │   ├── architecture/                     # HexagonalArchitectureTest (ArchUnit)
        │   └── product/                          # domain/, application/, driver/, driven/
        └── resources/
            └── application-test.yaml
```

---

## 3. Decisões Arquiteturais (ADRs)

* **Separação de `config/` (raiz) vs. `<modulo>/config/`:** recursos únicos do processo (Security, DataSource, OpenAPI,
  `GlobalExceptionHandler`) vivem em `config/` na raiz e podem depender apenas de `shared/` — nunca de módulos de
  negócio. `<modulo>/config/` contém apenas o *wiring* de beans e properties exclusivas daquele subdomínio; remover a
  pasta de um módulo não deve quebrar o restante da aplicação.
* **Isolamento de `config/properties/`:** adaptadores em `driver/` e `driven/` nunca importam classes de `config/`. As
  classes `@ConfigurationProperties` em `<modulo>/config/properties/` são registradas via `@ConfigurationPropertiesScan`
  na `DemoApplication` (ou `@EnableConfigurationProperties` em `<modulo>/config/beans/`) e injetadas apenas no *wiring*
  (`beans/`), que repassa os valores necessários nos construtores dos adapters (ou via placeholders em anotações como
  `@KafkaListener`).
* **Isolamento da borda de entrada (`driver` não acessa `domain`):** controllers, consumers e schedulers convertem
  entradas externas para `Command`/`Query` e recebem `Result` (definidos em `application/ports/in`). Apenas o `UseCase`
  instancia ou altera agregados de `domain/models`.
* **Comunicação entre módulos (Bounded Contexts):** módulos irmãos (`product` vs. `order`) não se importam diretamente e
  nunca compartilham DTOs via `shared/`.
    * **Assíncrono via broker:** integração orientada a eventos (`driven/postgres/outbox` + `driven/kafka` publica;
      `driver/kafka` consome com idempotência / *Inbox*).
    * **Síncrono via contrato externo gRPC/Protobuf (adotado neste repositório — `ADR-001` e `ADR-003`):**
      `order/driven/grpc` consome `product/driver/grpc` exclusivamente via contrato gerado **fora** do `basePackage`
      (`com.example.contracts..`). Contratos IDL externos são o único artefato compartilhável nas bordas `grpc`;
      `shared/` permanece proibido para DTOs de transporte.
    * **Síncrono in-process em monólito modular (exceção controlada):** quando a consulta síncrona for inevitável no mesmo
      processo sem rede, `order` cria um adaptador em `order/driven/product/` implementando uma `OutputPort` local e
      chamando exclusivamente uma `InputPort` de `product`. Essa abordagem exige **exceção dupla no ArchUnit** (Regra 4
      de isolamento entre módulos e Regra 3 de `driven` → `ports.in`, mantendo bloqueio a `usecases`) e constitui
      exceção explícita à ADR de nomenclatura por tecnologia (`product` identifica o módulo-alvo).
* **Tratamento de erros desacoplado:** todas as exceções em `<modulo>/domain/exceptions/` estendem
  `shared/domain/DomainException` (que estende `RuntimeException`) e fornecem um código de erro estável e uma
  classificação pura (`ErrorCategory`: `NOT_FOUND`, `CONFLICT`, `BUSINESS_RULE`, `VALIDATION`, `UNAUTHORIZED`, `FORBIDDEN`,
  `EXTERNAL_DEPENDENCY`), sem tipos HTTP ou gRPC.
    * Na borda HTTP, `config/web/GlobalExceptionHandler` traduz qualquer `DomainException` e erros de validação HTTP
      para **RFC 9457 (`ProblemDetail`)** (mapeando `EXTERNAL_DEPENDENCY` para HTTP `503`) sem conhecer módulos
      específicos.
    * Na borda gRPC, `config/grpc/GlobalGrpcExceptionHandler` traduz `DomainException` para `io.grpc.Status` (mapeando
      `EXTERNAL_DEPENDENCY` para `Status.UNAVAILABLE`) com trailers `Metadata` (`error-code` e `error-category`).
    * `IllegalArgumentException` (ex.: `require(...)` em Value Objects) também é traduzida pelos handlers globais para
      HTTP `400 Bad Request` e gRPC `Status.INVALID_ARGUMENT`.
    * Adaptadores de saída (`driven/grpc` e `driven/restclient`) traduzem exceções remotas na fronteira para
      `DomainException` do módulo consumidor e encapsulam deadlines/timeouts (`withDeadlineAfter`), retries e Circuit
      Breaker (configurados e injetados via `<modulo>/config/beans/`).
* **Paginação sem vazar Spring Data para o Core:** casos de uso e portas utilizam `PageQuery` e `PageResult<T>` de
  `shared/application/pagination/`. A conversão para `Pageable`/`PageRequest`/`Page` do Spring Data acontece
  exclusivamente em `driven/postgres/` e `driver/web/`.
* **Transações sem acoplar o Core ao Spring:** UseCases não usam `@Transactional`. Operações atômicas envolvendo
  múltiplos repositórios ou Outbox recebem `shared/application/ports/out/TransactionPort` (implementado via
  `TransactionTemplate` em `config/database/SpringTransactionAdapter`) ou um decorator transacional em
  `<modulo>/config/beans/`. É **proibido** executar I/O remoto (chamadas gRPC, HTTP ou publicação síncrona em broker)
  dentro de `TransactionPort.execute { ... }` para não reter conexões JDBC durante latência de rede (`ADR-003`).
* **Jobs agendados (`@Scheduled`):**
    * **Gatilho de negócio** (ex.: expirar reservas ou cancelar pedidos pendentes) é um Driving Adapter em
      `<modulo>/driver/scheduler/` chamando `ports/in`.
    * **Mecanismo de infraestrutura** (ex.: relay da tabela Outbox para o Kafka) permanece encapsulado em
      `<modulo>/driven/postgres/outbox/`.
* **Consistência entre banco e mensageria (evitar *dual-write*):** quando um caso de uso precisar persistir estado no
  banco e garantir publicação de evento no broker, utilize **Transactional Outbox**. O adaptador de persistência em
  `driven/postgres/` (ou `driven/postgres/outbox/`) implementa `*EventPublisherPort` (`ports/out/messaging`) gravando o
  evento na tabela de outbox dentro da mesma transação JDBC do agregado; o job `@Scheduled` em `driven/postgres/outbox/`
  aciona `*Publisher` (`driven/kafka/publishers/`) apenas como relay para o broker (sem que `*Publisher` implemente
  `ports.out`). Consumidores em `driver/kafka/consumers/` devem garantir idempotência (*Inbox pattern* / deduplicação
  por ID de evento).
* **Clientes HTTP declarativos:** prefira `@HttpExchange` com `RestClient` em `driven/restclient/` em vez de Spring
  Cloud OpenFeign.
* **Concorrência síncrona com Virtual Threads:** habilite `spring.threads.virtual.enabled=true` em `application.yaml`
  para manter `domain/` e `application/` síncronos e idênticos entre Java e Kotlin (sem espalhar `suspend` pelas
  interfaces do core).
* **Adaptadores nomeados pela tecnologia:** nomeie subpacotes de `driver/` e `driven/` pela tecnologia concreta
  (`postgres`, `kafka`, `restclient`, `web`, `scheduler`) em vez de rótulos genéricos (`persistence`, `messaging`).

---

## 4. Convenções: Java 21+ vs. Kotlin 2.x

| Elemento                                      | Java 21+                                                            | Kotlin 2.x                                                                                                                                |
|:----------------------------------------------|:--------------------------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------------------------|
| **Value Objects (`domain/valueobjects`)**     | `record` com validação no *compact constructor*                     | `@JvmInline value class` (1 campo) ou `data class` (múltiplos campos) com `init { require(...) }`                                         |
| **Projetos Híbridos (Java + Kotlin)**         | —                                                                   | Evitar `@JvmInline value class` em APIs públicas chamadas por Java (sofre *name mangling*); usar `data class`                             |
| **Domain Events (`domain/events`)**           | `sealed interface` + `record`                                       | `sealed interface` + `data class`                                                                                                         |
| **Commands / Queries / Results / Pagination** | `record`                                                            | `data class`                                                                                                                              |
| **Ports (`ports/in`, `ports/out`)**           | `interface`                                                         | `fun interface` (quando 1 método) ou `interface`                                                                                          |
| **Mappers (`**/mappers/**`)**                 | MapStruct (`*Mapper` / `*MapperImpl`) ou classe utilitária estática | *Extension functions* *top-level* em arquivos `*Mapper.kt` (compila para `*MapperKt`)                                                     |
| **Null-safety no Core**                       | `@NullMarked` (JSpecify) em `package-info.java`                     | Nativo do sistema de tipos (`T` vs. `T?`)                                                                                                 |
| **Bean Validation (`driver/web/dto`)**        | `@NotBlank`, `@Positive`, `@Valid` nos componentes do `record`      | Sempre usar *use-site target* explícito: `@field:NotBlank`, `@field:Positive`, `@field:Valid`                                             |
| **Serialização JSON (Jackson)**               | Nativo para `record`                                                | Incluir `jackson-module-kotlin` (Jackson 3 em `tools.jackson.module` no Spring Boot 4.x+)                                                 |
| **JPA Entities (`driven/postgres/entities`)** | `class` mutável comum (nunca `record`)                              | `class` comum mutável (nunca `data class`); `kotlin("plugin.jpa")` gera construtor *no-arg* e `allOpen` lista `@Entity`, `@Embeddable` e `@MappedSuperclass` para proxies do Hibernate (`kotlin("plugin.spring")` cobre apenas beans/estereótipos Spring) |
| **Injeção de Dependência**                    | Construtor (sem `@Autowired` ou `@Value` em campos)                 | Construtor primário (sem `@Autowired` ou `@Value` em campos)                                                                              |

> **Validação em Value Objects vs. `driver/`:** mantenha a validação estrutural de payload (Bean Validation / DTOs) na
> borda `driver/`. No domínio, `IllegalArgumentException` lançada por `require(...)` ou *compact constructor* é
> traduzida pelos handlers globais para HTTP `400 Bad Request` / gRPC `Status.INVALID_ARGUMENT`; quando o contrato
> exigir um `errorCode` de negócio específico, lance uma subclasse de `DomainException` com `ErrorCategory.VALIDATION`.

---

## 5. Governança Automatizada (ArchUnit)

As fronteiras arquiteturais são validadas automaticamente em CI pela suíte `architecture/HexagonalArchitectureTest`
(`archunit-junit6`, versão declarada em `build.gradle.kts`, para Spring Boot 4.x+). O pacote raiz é resolvido
dinamicamente via `BasePackageLocationProvider` a partir do `package` da própria classe de teste.

### Regras garantidas no build

1. **Camadas e Contenção:** exceto pela classe `*Application` diretamente no pacote raiz (`<basePackage>`), toda classe
   em qualquer subpacote (`<modulo>/`, `shared/` ou `config/` global) deve residir em `..domain..`, `..application..`,
   `..driver..`, `..driven..` ou `..config..`, respeitando a direção `driver`/`driven` → `application` → `domain` (com
   `config` apenas compondo beans sem ser acessada por nenhuma camada) — pacotes soltos como `utils/` quebram o build.
2. **Pureza do Core:** `domain` acessa apenas `..domain..` (inclui `shared/domain`, sem `shared/application`),
   `application` acessa apenas `..application..` e `..domain..`, e `shared` acessa apenas `shared..`; além disso, o Core
   só pode depender de primitivos/arrays primitivos, `java.lang..`, `java.util..`, `java.time..`, `java.math..` (mais
   `java.io.Serializable` e `java.io.Serial`), `kotlin..`, `org.jetbrains.annotations..` e
   `org.jspecify.annotations..` — bloqueando `java.sql..`, `java.net..`, `java.io.*` e `java.nio..`. **O Core não
   realiza logging** (`org.slf4j..` fica restrito aos adaptadores `driver`/`driven` e handlers em `config/`).
3. **Fronteiras de Adaptadores:** `driver` não acessa `domain` (nem `shared/domain`), `usecases`, `ports.out` (incluindo
   `shared/application/ports/out`) nem `driven`; `driven` não acessa `driver`, `usecases`, `ports.in` nem `config`
   (exceção controlada apenas para adaptadores síncronos inter-módulo em monólito modular, liberando `ports.in` do
   módulo-alvo no ArchUnit enquanto mantém o bloqueio a `usecases`, `driver` e `config`); nenhum adaptador acessa
   `config`.
4. **Isolamento de Módulos e Ciclos:** módulos irmãos (`product` vs. `order`) e o `config/` global não podem depender de
   módulos de negócio — apenas `shared/` pode ser consumido transversalmente (exceto adaptadores síncronos inter-módulo
   explicitamente documentados em monólito modular); o grafo de pacotes é livre de ciclos.
5. **Convenções e Blindagem JPA/Spring:**
    * Sufixos obrigatórios: `*UseCase` (implementando `ports.in`, sem `@Service`/`@Component`/`@Transactional`),
      `*InputPort`, `*Port`, `*Command`, `*Query`, `*Result`, `*Controller` (`@RestController`/`@Controller` apenas em
      `driver.web.controllers`), `*GrpcService` (`io.grpc.BindableService` apenas em `driver.grpc.services`),
      `*Consumer`, `*Scheduler`, `*Adapter` (implementando `ports.out`), `*Publisher` (em `driven.<tech>.publishers`,
      atuando como relay de Outbox ou implementando `ports.out.messaging`), `*Mapper`/`*MapperKt`/`*MapperImpl`,
      `*Entity` e `*Exception`.
    * Adaptadores HTTP (`driver.web`) e PostgreSQL (`driven.postgres`) são proibidos de importar classes `io.grpc..`,
      `com.google.protobuf..` ou `..contracts..`.
    * Exceções em `..domain.exceptions..` devem obrigatoriamente estender `shared/domain/DomainException` (evitando
      escape do `GlobalExceptionHandler` para HTTP `500` ou do `GlobalGrpcExceptionHandler` para `Status.INTERNAL`).
    * Tipos anotados com `@Entity`, `@Embeddable` ou `@MappedSuperclass` devem ficar em `driven` e nunca podem ser Java
      `record` nem Kotlin `data class`.
6. **Higiene Geral:** proibido *field injection* (`@Autowired`/`@Inject`/`@Resource`/`@Value` em campo), `System.out`/
   `println`, `java.util.logging` e lançamento de exceções genéricas (`Exception`, `RuntimeException`, `Throwable`,
   `Error`).

---

## 6. Estratégia de Testes (Pirâmide de 7 Camadas)

| Pacote em `src/test` | Camada / Tipo de Teste | Ferramentas | Escopo |
|:---|:---|:---|:---|
| **`<modulo>/domain/`** | Unitário de domínio | JUnit | Invariantes de entidades, Value Objects e Domain Services (sem Spring) |
| **`<modulo>/application/`** | Unitário de aplicação | JUnit + Fakes em memória | Orquestração de `*UseCase` dublando `ports/out` e `TransactionPort` (sem Spring) |
| **`<modulo>/driver/web/`** | Slice Web / Contrato HTTP | `@WebMvcTest` + `MockMvcTester` | Validação de DTOs, status HTTP, serialização JSON e `GlobalExceptionHandler` (RFC 9457) |
| **`<modulo>/driver/grpc/`, `<modulo>/driven/grpc/`** | gRPC Stubs In-Process | `InProcessServerBuilder` / `InProcessChannelBuilder` | Contrato `.proto`, deadlines (`DEADLINE_EXCEEDED`), mapeamento de `Status`, streaming e `GlobalGrpcExceptionHandler` |
| **`<modulo>/driven/restclient/`** *(opcional)* | Slice / Stub HTTP Cliente | `@RestClientTest` / WireMock | Contratos HTTP externos, timeouts, retries/Circuit Breaker e tradução de falhas na fronteira para `DomainException` |
| **`<modulo>/driver/kafka/`, `<modulo>/driven/kafka/`** *(opcional)* | Slice de Mensageria | Testcontainers Kafka | Serialização, consumo idempotente (*Inbox*), DLQ e publicação de eventos via `*Publisher` |
| **`<modulo>/driven/postgres/`** | Slice de Persistência | `@DataJpaTest` + Testcontainers PostgreSQL | Migrations Flyway, queries JPA/SQL nativas, constraints únicas, paginação determinística e `outbox/` *(opcional: gravação atômica na transação + relay `@Scheduled`)* |
| **`architecture/`** | Governança | ArchUnit | Valida camadas, isolamento de módulos, pureza do core, blindagem gRPC e convenções |
| **`integration/`, `performance/`, `e2e/`** | Integração, Guardrails e E2E | `@SpringBootTest`, `@AutoConfigureTestGrpcTransport`, `StatementInspector`, `@LocalGrpcServerPort` | Orçamentos SQL sem N+1, benchmarks sob demanda e jornada E2E HTTP + gRPC TCP/HTTP/2 real (`Health` + `ServerReflection`) |

---

## 7. Checklist ao Criar um Novo Projeto a partir deste Template

Consulte [docs/template-bootstrap.md](../template-bootstrap.md) para o roteiro completo de **Dia 0**. Em resumo:

1. Renomeie o pacote base em `src/main` e `src/test` e atualize **apenas a linha 1 (`package`)** de
   `HexagonalArchitectureTest`.
2. Garanta `@ConfigurationPropertiesScan` na `*Application` (ou `@EnableConfigurationProperties` em cada
   `<modulo>/config/beans/`) para registrar os `record`/`data class` de `config/properties/`.
3. Ajuste `rootProject.name` em `settings.gradle.kts`, nome da imagem no `Dockerfile` e metadados/dependências do
   projeto em `build.gradle.kts`.
4. Se o projeto usar Kotlin, confirme `jackson-module-kotlin`, `kotlin("plugin.jpa")` e o bloco `allOpen` (`@Entity`,
   `@Embeddable`, `@MappedSuperclass`) em `build.gradle.kts`.
5. Crie o primeiro Bounded Context real seguindo `<modulo>/{domain,application,driver,driven,config}`, remova os
   módulos e artefatos de exemplo do quickstart (`product/`, `order/`, contrato `.proto` de exemplo e ajuste as
   migrations Flyway conforme [docs/template-bootstrap.md](../template-bootstrap.md)), mantenha `domainShouldBePure` e
   `applicationShouldOnlyDependOnDomainAndStdlib` **sem** `.allowEmptyShould(true)` (já ativo no template) e valide com
   `./gradlew check` / `.\gradlew.bat check` antes do primeiro PR.