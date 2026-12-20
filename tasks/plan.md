# Plano de Implementação: Serviço Didático com Spring gRPC + Arquitetura Hexagonal

> **Nota para novos serviços derivados deste template:** este arquivo registra o histórico de construção do próprio
> template de referência (`product` e `order`). Zere ou substitua este plano durante o bootstrap de **Dia 0** conforme
> [docs/template-bootstrap.md](../docs/template-bootstrap.md).

## Visão Geral

Implementação incremental de uma aplicação de aprendizado de gRPC sobre Spring Boot 4.2.0, Kotlin 2.4.21, Java 25 LTS e
PostgreSQL 18.4, estruturada em Arquitetura Hexagonal com dois módulos independentes (`product` e `order`) que se
comunicam exclusivamente via contrato Protobuf (`product_catalog.proto`) sobre gRPC.

## Decisões Arquiteturais

1. **Pacote IDL externo (`com.example.contracts.product.v1`):** Isola classes geradas pelo `protoc` fora do
   `basePackage` (`com.example.demo_spring_grpc`), evitando falsos positivos do ArchUnit em código gerado e permitindo
   que `product` (server) e `order` (client) compartilhem o contrato sem acoplamento de módulos.
2. **Dinheiro em centavos (`int64 price_in_cents` + `string currency`):** Protocol Buffers não possui tipo decimal exato
   nativo (`BigDecimal`); representar dinheiro em centavos evita imprecisão de ponto flutuante (`double`/`float`).
3. **Semântica de erros unificada nas bordas:** Exceções de domínio estendem `shared.domain.DomainException` com
   `ErrorCategory`; `GlobalExceptionHandler` traduz para RFC 9457 `ProblemDetail` (`HttpStatus.UNPROCESSABLE_CONTENT` no
   Spring Framework 7) e `GlobalGrpcExceptionHandler` traduz para `io.grpc.Status` + `Metadata` trailers (`error-code`,
   `error-category`).
4. **Concorrência e transações:** Virtual Threads habilitadas (`spring.threads.virtual.enabled=true`), Optimistic
   Locking (`@Version var version: Long? = null`) no JPA/Hibernate 7 e chamada RPC gRPC em `PlaceOrderUseCase` executada
   fora da transação JDBC local para não segurar conexão do pool durante I/O de rede.
5. **Deadlines obrigatórios no gRPC Client:** `ProductCatalogGrpcAdapter` aplica
   `withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)` configurado via `OrderGrpcClientProperties` injetado apenas em
   `OrderBeanConfig`.
6. **Governança de Git manual:** Nenhum commit ou push será criado; todo o trabalho permanece no workspace para inspeção
   humana.

## Lista de Tarefas por Fase

### Fase 1: Fundação e Contratos

- [x] Task 1: Build (`build.gradle.kts`), PostgreSQL 18.4, contrato `.proto`, migration Flyway e
  `HexagonalArchitectureTest.kt`
- [x] Task 2: Kernel `shared/` e infraestrutura global `config/` (`SpringTransactionAdapter`, `GlobalExceptionHandler`,
  `GlobalGrpcExceptionHandler`, `OpenApiConfig`)

### Checkpoint: Fundação

- [x] `.\gradlew.bat generateProto` gera stubs gRPC corretamente
- [x] `HexagonalArchitectureTest` passa sem violações

### Fase 2: Módulo `product` (Provedor gRPC Server + REST + Postgres)

- [x] Task 3: Core puro de `product` (`domain` + `application`) guiado por TDD
- [x] Task 4: Adaptadores de `product` (`driven/postgres`, `driver/grpc`, `driver/web`, `config/beans`) + `@WebMvcTest`

### Checkpoint: Módulo `product`

- [x] Testes unitários, slice `@WebMvcTest` e `HexagonalArchitectureTest` passam

### Fase 3: Módulo `order` (Consumidor gRPC Client) e Integração Ponta a Ponta

- [x] Task 5: Módulo `order` completo (`domain`, `application`, `driven/grpc`, `driven/postgres`, `driver/web`,
  `config`) + endurecimento do `HexagonalArchitectureTest`
- [x] Task 6: Testes de integração reais (`@AutoConfigureTestGrpcTransport` + Testcontainers `postgres:18.4`)

### Checkpoint: Integração Completa

- [x] `.\gradlew.bat check` passa integralmente

### Fase 4: Documentação Didática e Revisão Final

- [x] Task 7: Guia didático `README.md`, atualização cirúrgica de `ARCHITECTURE.md` e revisão final
  (`Definition of Done`)

### Fase 5: Template `kotlin-spring-grpc-template` e Pirâmide Completa de Testes

- [x] Task 9: Renomear projeto (`settings.gradle.kts`, `application.yaml`), pacote raiz
  (`com.example.kotlin_spring_grpc_template`) e documentação para `kotlin-spring-grpc-template`
- [x] Task 10: Implementar camada gRPC Stubs In-Process (`ProductCatalogGrpcAdapterTest` e `ProductGrpcServiceTest`) com
  `InProcessServerBuilder`
- [x] Task 11: Migrar Web Slices (`ProductControllerTest`, `OrderControllerTest`) para `MockMvcTester` + AssertJ
  completando matriz de erros RFC 9457
- [x] Checkpoint: Pós-Tasks 9–11 (suíte verde após renomeação, stubs gRPC e Web Slices)
- [x] Task 12: Implementar slices de persistência `@DataJpaTest` (`ProductPostgresAdapterTest` e
  `OrderPostgresAdapterTest`) contra PostgreSQL 18.4
- [x] Task 13: Implementar teste E2E real sobre rede TCP/HTTP/2 (`OrderAndCatalogE2EIT`, sem
  `@AutoConfigureTestGrpcTransport`), validando Health e Reflection gRPC
- [x] Task 14: Atualizar documentação da pirâmide (`docs/padroes/padroes-kotlin-spring-boot-4-e-grpc.md`, `README.md`),
  executar revisão multi-eixo e `.\gradlew.bat check --rerun-tasks`

### Fase 6: Auditoria Completa de `/src` (`agent-skills`) e Endurecimento

- [x] Task 15: Endurecimento de `shared/` (`PageQuery`, `PageResult.map`), domínio e casos de uso (`Money`, `Product`,
  `Sku`, `ProductCategory`, `OrderMoney`, `OrderAmountOverflowException`, `Order`, `PlaceOrderUseCase`,
  `ReserveStockUseCase`) + expansão dos testes unitários de domínio e aplicação
- [x] Task 16: Endurecimento de gRPC servidor/cliente (`GlobalGrpcExceptionHandler`, `ProductGrpcMapper`,
  `ProductGrpcService`, `OrderGrpcClientProperties`, `OrderCatalogGrpcMapper`, `ProductCatalogGrpcAdapter`) +
  `GlobalGrpcExceptionHandlerTest` e expansão de `ProductGrpcServiceTest` / `ProductCatalogGrpcAdapterTest`
- [x] Task 17: Endurecimento HTTP/RFC 9457/OpenAPI/Config (`GlobalExceptionHandler` via `ResponseEntityExceptionHandler`,
  `HttpSecurityHeadersFilter`, `RequestBodySizeLimitFilter`, limites DTOs, desacoplamento `OpenApiConfig`,
  `application.yaml` e `application-prod.yaml`) + `WebHardeningTest` e expansão dos Web Slices
- [x] Task 18: Defesa na persistência, testes `@DataJpaTest`/`SpringTransactionAdapterTest`, desacoplamento de
  `SqlCaptureTestConfig`, guardrail contra overselling e expansão de IT/E2E
- [x] Task 19: Polimento pós-revisão de sanitização/URI, atualização documental (`docs/`, `README.md`, `tasks/`) e
  validação final com `.\gradlew.bat check --rerun-tasks` (18 suítes ativas, 123 testes ativos, 0 falhas/erros)

### Checkpoint: Endurecimento Completo (`/src`)

- [x] `.\gradlew.bat check --rerun-tasks` passa integralmente (`123` testes ativos + `4` benchmarks sob demanda; `32/32` ArchUnit)

### Fase 7: Consolidação do Template, Resilience4j e Onboarding para PRD / Agentes de IA

- [x] Task 20: Restringir `compose.yaml` (`127.0.0.1:5432:5432`), consolidar índices compostos na migration `V1` (removendo `V2`) e adicionar `"..contracts.."` à regra `nonGrpcAdaptersShouldNotDependOnGrpcOrProtobuf` do `HexagonalArchitectureTest.kt`
- [x] Task 21: Integrar Circuit Breaker (`spring-cloud-starter-circuitbreaker-resilience4j`) no cliente gRPC de `order` (`ProductCatalogGrpcAdapter` + `OrderBeanConfig` + `application.yaml` com `disable-thread-pool: true` e `disable-time-limiter: true`) + testes in-process (`ProductCatalogGrpcAdapterTest`) e IT (`ProductGrpcAndOrderIntegrationTest`)
- [x] Task 22: Adaptar `AGENTS.md` (protocolo Dia 0 vs. Dia 1+), criar `docs/fluxo-demandas-e-features.md`, atualizar `docs/template-bootstrap.md`, `ADR-003`, `padroes-kotlin-spring-boot-4-e-grpc.md`, `visao-geral-hexagonal.md`, `README.md` e validar tudo com `.\gradlew.bat check --rerun-tasks` (`18` suítes ativas, `126` testes ativos, `32/32` ArchUnit)

## Riscos e Mitigações

| Risco                                                                                                           | Impacto | Mitigação                                                                                                                          |
|:----------------------------------------------------------------------------------------------------------------|:--------|:-----------------------------------------------------------------------------------------------------------------------------------|
| Pacotes de teste modularizados do Spring Boot 4.2.0 (`WebMvcTest`, `AutoConfigureTestGrpcTransport`, Jackson 3) | Médio   | Usar starters dedicados (`spring-boot-starter-webmvc-test`, `spring-boot-starter-grpc-server-test`) e imports oficiais verificados |
| Classes `*Kt` top-level em Kotlin violando regras de sufixo do ArchUnit                                         | Alto    | Manter funções/constantes top-level exclusivamente em `..mappers..`; usar `private companion object` nas demais classes            |
| Hibernate 7 + `@Id` UUID pré-gerado + `@Version` causando `StaleObjectStateException`                           | Alto    | Usar `@Version var version: Long? = null` e carregar entidade gerenciada no `save` de atualização antes de `saveAndFlush`          |
| Daemon Docker/Rancher Desktop parado impedindo Testcontainers                                                   | Alto    | Validar `docker info` antes da etapa de integração; reportar imediatamente se indisponível                                         |
