# AGENTS.md — Contexto e Regras do Projeto `kotlin-spring-grpc-template`

Arquivo de nível 1 (*always-on*) para agentes de IA e engenheiros que operam neste repositório. Segue o princípio de
*progressive disclosure*: mantenha este arquivo enxuto e consulte os documentos em `docs/` apenas quando a tarefa exigir
detalhes da área correspondente.

---

## 1. Visão Geral

Template reutilizável em **Kotlin + Spring Boot 4.2** estruturado conforme a **Explicit Architecture**
(**Arquitetura Hexagonal / Onion / DDD**) combinada com **Package-by-Feature (`Component`)**. Os módulos **`product`** e
**`order`** incluídos neste repositório são **exemplos de referência do quickstart** para demonstrar dois Bounded
Contexts desacoplados no mesmo processo — nos projetos derivados deste template, eles devem ser substituídos pelos
Bounded Contexts do domínio real:

- **`product`** (`com.example.kotlin_spring_grpc_template.product`, exemplo produtor): gerencia catálogo e estoque no
  PostgreSQL 18.4, expondo **gRPC Server** (`Unary` + `Server-Streaming`) e **REST** sobre as mesmas `InputPort`s.
- **`order`** (`com.example.kotlin_spring_grpc_template.order`, exemplo consumidor): recebe pedidos via **REST** e
  reserva
  estoque em `product` exclusivamente via **gRPC Client** (`BlockingStub` com deadline explícito e Circuit Breaker
  Resilience4j), sem importar classes do pacote `product`.

### Protocolo de Entrada para Demandas (`Dia 0` vs. `Dia 1+`)

- **Se o repositório ainda estiver no estado template** (`com.example.kotlin_spring_grpc_template` ou módulos de exemplo
  `product`/`order` presentes) e o usuário enviar um **PRD, Design Doc, Feature ou História** de um novo serviço: não
  codifique o novo domínio misturado aos exemplos. Consulte [docs/template-bootstrap.md](docs/template-bootstrap.md),
  confirme antes os parâmetros de inicialização (`rootProject.name`, `group`, `basePackage`, pacote IDL `.proto`,
  remoção dos exemplos e estratégia `V1`→`V2 drop`→`V3`) e só então inicie a implementação.
- **Quando o serviço já estiver inicializado (`Dia 1+`):** ao receber um **PRD, Design Doc, Feature ou História**,
  consulte [docs/fluxo-demandas-e-features.md](docs/fluxo-demandas-e-features.md) para triagem e ordem canônica das
  camadas.

---

## 2. Tech Stack

- **Runtime / Linguagem:** Java `25 LTS` (`25.0.5.1+2-tem` em `.sdkmanrc`), Kotlin `2.4.21`, Virtual Threads habilitadas
  (`spring.threads.virtual.enabled=true`).
- **Build:** Gradle Wrapper `9.9.4` (`.\gradlew.bat` / `./gradlew`).
- **Framework:** Spring Boot `4.2.0` (Spring Framework `7.x`, Jackson 3 `tools.jackson.*`).
- **gRPC / Protobuf / Resiliência:** `spring-boot-starter-grpc-server`, `spring-boot-starter-grpc-client`,
  `io.grpc:grpc-services` (Server Reflection + Health), plugin `com.google.protobuf` `0.9.6` (`proto3`) e
  `spring-cloud-starter-circuitbreaker-resilience4j` (Circuit Breaker em clientes gRPC).
- **Banco / Migrations:** PostgreSQL `18.4` (`compose.yaml` e Testcontainers), Spring Data JPA (Hibernate 7) e Flyway.
- **Qualidade / Pirâmide de Testes:** ArchUnit JUnit 6 (`archunit-junit6:1.5.1`), unitários puros com Fakes,
  `@WebMvcTest` +
  `MockMvcTester`, `InProcessServerBuilder` (gRPC Stubs), `@DataJpaTest` (PostgreSQL 18.4 + Flyway), ITs
  `@AutoConfigureTestGrpcTransport` + `StatementInspector` e E2E HTTP/2 real com `@LocalGrpcServerPort`.

---

## 3. Pirâmide de Testes por Camada (Padrão do Template)

Todo Bounded Context (`<modulo>`) adicionado em projetos derivados deste template deve seguir a organização por camadas
abaixo em `src/test/kotlin/<basePackage>`:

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

| Camada                      | Pacote em `src/test`                             | Padrão / Ferramenta                                                                                                                                     | Quando criar / atualizar                                                            |
|:----------------------------|:-------------------------------------------------|:--------------------------------------------------------------------------------------------------------------------------------------------------------|:------------------------------------------------------------------------------------|
| **Unitários (Core)**        | `<modulo>/domain/`, `<modulo>/application/`      | Kotlin/JUnit 6 puros sem Spring; VOs, invariantes e Use Cases com Fakes em memória                                                                      | Toda nova regra de negócio, agregado, VO, política ou Use Case                      |
| **Web Slices**              | `<modulo>/driver/web/`, `config/web/`            | `@WebMvcTest` + `MockMvcTester` + Fakes das `InputPort`s + `GlobalExceptionHandler` (RFC 9457) + filtros HTTP           | Todo novo controller, DTO, validação `@Valid` ou erro HTTP                          |
| **gRPC Stubs In-Process**   | `<modulo>/driver/grpc/`, `<modulo>/driven/grpc/`, `config/grpc/` | `InProcessServerBuilder` / `InProcessChannelBuilder`; valida RPCs + `GlobalGrpcExceptionHandler` (server) e deadlines/Circuit Breaker/Status (client) | Todo novo RPC no `.proto`, mapper gRPC ou adaptador cliente gRPC                    |
| **Slices de Persistência**  | `<modulo>/driven/postgres/`, `config/database/`  | `@DataJpaTest` + `@AutoConfigureTestDatabase(replace = NONE)` + PostgreSQL + Flyway                                                                     | Toda nova entidade JPA, migration, constraint ou query customizada                  |
| **Governança (ArchUnit)**   | `architecture/`                                  | `HexagonalArchitectureTest` (regras de camada, pureza do Core e sufixos)                                                                                | Mantido na base do template (atualizar apenas `package` na linha 1 no novo serviço) |
| **Integração & Guardrails** | `integration/`, `performance/`, raiz             | `@SpringBootTest` + `@AutoConfigureTestGrpcTransport` + `StatementInspector` (orçamentos SQL e benchmarks sob demanda)                                  | Fluxos críticos cross-module e queries sujeitas a N+1/regressão                     |
| **E2E Real TCP/HTTP/2**     | `e2e/`                                           | `@SpringBootTest(RANDOM_PORT)` + `@LocalGrpcServerPort` (sem transporte in-process), `Health` e `ServerReflection`                                      | Jornadas críticas de ponta a ponta em rede HTTP + gRPC reais                        |

---

## 4. Comandos Executáveis

**Linux / macOS (Bash / Zsh):**

```bash
# Gerar classes Protobuf e stubs gRPC a partir de src/main/proto
./gradlew generateProto

# Validar as regras de arquitetura hexagonal (ArchUnit)
./gradlew test --tests "com.example.kotlin_spring_grpc_template.architecture.HexagonalArchitectureTest"

# Testes focados por módulo (<basePackage>.<modulo>.*) ou camada
./gradlew test --tests "com.example.kotlin_spring_grpc_template.product.*"
./gradlew test --tests "com.example.kotlin_spring_grpc_template.order.*"
./gradlew test --tests "com.example.kotlin_spring_grpc_template.order.driven.grpc.*" --tests "com.example.kotlin_spring_grpc_template.product.driver.grpc.*"
./gradlew test --tests "com.example.kotlin_spring_grpc_template.product.driven.postgres.*" --tests "com.example.kotlin_spring_grpc_template.order.driven.postgres.*"
./gradlew test --tests "com.example.kotlin_spring_grpc_template.e2e.*"

# Verificação completa (ArchUnit, unitários, Web/gRPC/JPA slices, ITs e E2E HTTP/2 real)
./gradlew check

# Executar benchmarks sob demanda (PerformanceBaselineBenchmarkTest)
PERF_BENCHMARK=true ./gradlew test --tests "com.example.kotlin_spring_grpc_template.performance.PerformanceBaselineBenchmarkTest" --rerun-tasks

# Subir PostgreSQL 18.4 (Docker Engine / Rancher Desktop / OrbStack / Colima) e iniciar a aplicação (HTTP :8080, gRPC :9090)
docker compose up -d
./gradlew bootRun
```

**Windows (PowerShell):**

```powershell
# Gerar classes Protobuf e stubs gRPC a partir de src/main/proto
.\gradlew.bat generateProto

# Validar as regras de arquitetura hexagonal (ArchUnit)
.\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.architecture.HexagonalArchitectureTest"

# Testes focados por módulo (<basePackage>.<modulo>.*) ou camada
.\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.product.*"
.\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.order.*"
.\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.order.driven.grpc.*" --tests "com.example.kotlin_spring_grpc_template.product.driver.grpc.*"
.\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.product.driven.postgres.*" --tests "com.example.kotlin_spring_grpc_template.order.driven.postgres.*"
.\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.e2e.*"

# Verificação completa (ArchUnit, unitários, Web/gRPC/JPA slices, ITs e E2E HTTP/2 real)
.\gradlew.bat check

# Executar benchmarks sob demanda (PerformanceBaselineBenchmarkTest)
$env:PERF_BENCHMARK = "true"; .\gradlew.bat test --tests "com.example.kotlin_spring_grpc_template.performance.PerformanceBaselineBenchmarkTest" --rerun-tasks; Remove-Item Env:\PERF_BENCHMARK

# Subir PostgreSQL 18.4 (Rancher Desktop / Docker) e iniciar a aplicação (HTTP :8080, gRPC :9090)
docker compose up -d
.\gradlew.bat bootRun
```

---

## 5. Mapa de Contexto sob Demanda (`docs/`)

Carregue apenas o documento necessário para a tarefa atual:

| Quando a tarefa envolver...                                          | Leia primeiro                                                                                                                                                               |
|:---------------------------------------------------------------------|:----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Inicializar novo serviço a partir deste template (Dia 0 / bootstrap) | [docs/template-bootstrap.md](docs/template-bootstrap.md)                                                                                                                    |
| Receber PRD, Design Doc, Feature ou História (Dia 1+)                | [docs/fluxo-demandas-e-features.md](docs/fluxo-demandas-e-features.md)                                                                                                      |
| Contrato `.proto`, RPCs Unary/Streaming, trailers gRPC               | [docs/endpoints/grpc-product-catalog.md](docs/endpoints/grpc-product-catalog.md)                                                                                            |
| Rotas HTTP, DTOs JSON, paginação ou RFC 9457                         | [docs/endpoints/rest-api.md](docs/endpoints/rest-api.md)                                                                                                                    |
| Módulos, camadas *Explicit Architecture*, fluxos ou regras ArchUnit | [docs/arquitetura/visao-geral-hexagonal.md](docs/arquitetura/visao-geral-hexagonal.md), [docs/arquitetura/TEMPLATE_HEXA_ARCHITECTURE.md](docs/arquitetura/TEMPLATE_HEXA_ARCHITECTURE.md) e [docs/arquitetura/explicit-architecture-onion.png](docs/arquitetura/explicit-architecture-onion.png) |
| Motivação de escolhas técnicas (por que foi feito assim)             | [docs/decisoes/](docs/decisoes/) (`ADR-001` a `ADR-005`)                                                                                                                    |
| Convenções Kotlin, entidades JPA, Spring Boot 4.2 e testes           | [docs/padroes/padroes-kotlin-spring-boot-4-e-grpc.md](docs/padroes/padroes-kotlin-spring-boot-4-e-grpc.md)                                                                  |
| Padrão de commits (`:emoji: tipo(escopo): descrição`)                | [docs/padroes/padroes-de-commit.md](docs/padroes/padroes-de-commit.md)                                                                                                      |
| Branches, Stacked PRs, Staging (`development`) e CI/CD               | [docs/ci-cd-e-branches.md](docs/ci-cd-e-branches.md)                                                                                                                      |
| Histórico do template e rastreamento (zerar no Dia 0)                | [tasks/plan.md](tasks/plan.md) e [tasks/todo.md](tasks/todo.md)                                                                                                             |

---

## 6. Regras Críticas e Armadilhas Conhecidas (Gotchas)

1. **Pureza do Core (validada sem `allowEmptyShould`):** `..domain..`, `..application..` e `shared..` não podem importar
   Spring, JPA, Jackson nem classes Protobuf (`com.example.contracts..` ou `com.google.protobuf..`).
2. **Pacote IDL externo:** `src/main/proto/product/v1/product_catalog.proto` gera classes em
   `com.example.contracts.product.v1` (fora de `com.example.kotlin_spring_grpc_template`). Não mova `java_package` para
   dentro do
   `basePackage`.
3. **Sem símbolos top-level fora de `..mappers..`:** funções, constantes ou `val log` declarados fora de classes em
   Kotlin geram classes `*Kt` que violam as regras de sufixo do `HexagonalArchitectureTest`. Use
   `private companion object`.
4. **Fronteiras de adaptadores:** `..driver..` nunca importa `..domain..` (nem `shared.domain`) nem `..config..`;
   `..driven..` nunca importa `..driver..`, `..application.ports.in..`, `..application.usecases..` nem `..config..`.
5. **Entidades JPA em Kotlin (Hibernate 7):** devem ficar em `..driven..`, terminar com `Entity`, ser `class` comum
   mutável (nunca `data class`), usar `@Version var version: Long? = null` (UUID pré-gerado no domínio) e estar cobertas
   pelo bloco `allOpen` no `build.gradle.kts`.
6. **Modularização Spring Boot 4.2 / Spring Framework 7 / Jackson 3:**
    - `@WebMvcTest` e `@AutoConfigureMockMvc` ficam em `org.springframework.boot.webmvc.test.autoconfigure.*`, e
      `MockMvcTester` fica em `org.springframework.test.web.servlet.assertj.MockMvcTester`.
    - `@AutoConfigureTestGrpcTransport` e `@LocalGrpcServerPort` ficam em
      `org.springframework.boot.grpc.test.autoconfigure.*`.
    - Canais nomeados de cliente gRPC usam `spring.grpc.client.channel.<nome>.target` (singular `channel` e `target`,
      nunca `channels.<nome>.address`).
    - `ObjectMapper` vem de `tools.jackson.databind.ObjectMapper` (Jackson 3).
    - HTTP 413 usa `HttpStatus.CONTENT_TOO_LARGE` e HTTP 422 usa `HttpStatus.UNPROCESSABLE_CONTENT` (evitar
      `PAYLOAD_TOO_LARGE` e `UNPROCESSABLE_ENTITY` depreciados).
    - Em construtores primários Kotlin de beans globais (como filtros em `config/web/`), use `@param:Value(...)` em vez de
      `@Value(...)` para não violar `noFieldInjection` no `HexagonalArchitectureTest`.
    - Use `src/main/resources/application-prod.yaml` (`SPRING_PROFILES_ACTIVE=prod`) como baseline de hardening em
      produção (desabilita Swagger UI e gRPC Reflection, restringe Actuator e reduz sampling de tracing).
7. **Idioma:** comentários, KDoc, logs SLF4J, mensagens de exceção e documentação devem ser escritos exclusivamente em
   **pt-BR**.
8. **Isolamento gRPC (`HexagonalArchitectureTest`):** implementações concretas de `io.grpc.BindableService` devem ficar
   exclusivamente em `..driver.grpc.services..` com sufixo `GrpcService`; adaptadores `..driver.web..` e
   `..driven.postgres..` não podem importar `io.grpc..`, `com.google.protobuf..` nem `..contracts..`.
9. **Pragmatismo *Explicit Architecture* ("use only what you need"):** não introduza `Command/Query Bus` nem
   `Event Bus` em memória no core sem requisito explícito; acione `*InputPort` diretamente a partir dos drivers e use
   Transactional Outbox + broker apenas quando houver mensageria assíncrona real.
10. **Resiliência com Virtual Threads + gRPC (`Resilience4j`):** ao usar
    `spring-cloud-starter-circuitbreaker-resilience4j` em clientes gRPC síncronos, mantenha
    `spring.cloud.circuitbreaker.resilience4j.disable-thread-pool: true` e `disable-time-limiter: true` (delegando o
    timeout ao `.withDeadlineAfter(...)` do gRPC), registre apenas falhas de infraestrutura em `record-exceptions` e
    ignore erros de negócio/validação em `ignore-exceptions`.

---

## 7. Fronteiras Operacionais

### Sempre fazer

- Ler os arquivos relevantes e um exemplo existente no módulo antes de editar código.
- Aplicar `withDeadlineAfter(...)` em toda chamada de cliente gRPC e executar I/O remoto fora de
  `TransactionPort.execute { ... }`.
- Acompanhar toda mudança de regra de negócio, endpoint REST, contrato/adaptador gRPC ou query JPA com testes na camada
  correspondente da pirâmide (Seção 3).
- Executar testes focados a cada mudança de comportamento e `.\gradlew.bat check` antes de concluir tarefas de código.
- Atualizar `docs/` e `tasks/todo.md` quando contratos, decisões arquiteturais ou padrões mudarem.
- Respeitar a governança de branches em [docs/ci-cd-e-branches.md](docs/ci-cd-e-branches.md): toda branch/PR destinada à
  `main` deve ser derivada da `main` (ou de outra branch em stack derivada da `main`), nunca de `development`.
- Seguir o padrão de commits em [docs/padroes/padroes-de-commit.md](docs/padroes/padroes-de-commit.md)
  (`iuricode/padroes-de-commits`, formato `:emoji: tipo(escopo opcional): descrição` em pt-BR) sempre que o usuário
  solicitar ou autorizar explicitamente um `git commit`.

### Perguntar antes

- Alterar qualquer regra existente em `HexagonalArchitectureTest.kt`.
- Adicionar ou alterar dependências em `build.gradle.kts`.
- Modificar migrations Flyway já aplicadas ou remover arquivos existentes do repositório (exceto durante o bootstrap de
  Dia 0 solicitado explicitamente pelo usuário, seguindo
  [docs/template-bootstrap.md](docs/template-bootstrap.md)).

### Nunca fazer

- Executar `git commit`, `git push` ou alterações de branch automaticamente sem solicitação explícita do usuário (por
  padrão, deixar tudo no workspace para revisão manual via `git status` / `git diff`).
- Lançar exceções genéricas (`RuntimeException`, `Exception`, `Throwable`, `Error`) ou usar `println` /
  `java.util.logging` / field injection.
- Ignorar, comentar ou enfraquecer testes para obter build verde.
