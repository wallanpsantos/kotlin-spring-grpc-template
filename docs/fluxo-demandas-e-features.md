# Fluxo para Demandas, PRDs, Design Docs e Histórias (`Dia 1+`)

Guia operacional para engenheiros e agentes de IA (**Antigravity**, **OpenAI Codex**, **Cursor** e **Claude Code**)
implementarem novas funcionalidades, endpoints, RPCs ou Bounded Contexts neste repositório sem violar a
*Explicit Architecture*, os contratos nem a pirâmide de testes.

> **Descoberta de instruções no Claude Code:** este repositório mantém apenas [AGENTS.md](../AGENTS.md) na raiz (padrão
> único multi-ferramenta, sem `CLAUDE.md`). Ao usar **Claude Code** em configurações que não carreguem `AGENTS.md`
> automaticamente, inicie a sessão solicitando explicitamente: `Leia AGENTS.md e ...`.

---

## 1. Triagem Inicial Antes de Escrever Código

1. **Detectar o estado do repositório:**
   - Se o projeto ainda estiver com o pacote `com.example.kotlin_spring_grpc_template` ou com os módulos de exemplo
     `product`/`order` presentes, **pare antes de criar código de negócio** e siga primeiro o roteiro de bootstrap em
     [template-bootstrap.md](template-bootstrap.md) (confirmando `rootProject.name`, `group`, `basePackage`, pacote IDL
     externo e estratégia para remover ou dropar os exemplos).
2. **Validar ambiguidades do PRD / Design Doc / História:**
   Antes de implementar a demanda em um serviço já inicializado, confirme os pontos que mudam contrato ou comportamento:
   - **Bounded Context (`<modulo>`):** pertence a um módulo existente ou exige um novo `<modulo>` isolado?
   - **Interfaces de entrada (`driver`):** HTTP REST (`*OpenApi` + `*Controller`), gRPC (`Unary` e/ou `Server-Streaming`),
     ou ambos sobre a mesma `InputPort`?
   - **Integrações externas (`driven`):** chamadas gRPC/HTTP síncronas têm *deadline* máximo definido, política de
     **Circuit Breaker** e comportamento de indisponibilidade (`503` / `UNAVAILABLE`)? Precisa de mensageria assíncrona
     (Transactional Outbox)?
   - **Concorrência, idempotência e banco:** há atualização concorrente sujeita a *lost update* (`UPDATE ... RETURNING` ou
     `@Version`), chave de unicidade/idempotência e índices compostos para consultas paginadas/streaming?
   - **Limites e matriz de erros:** tamanhos máximos de payload, limites de paginação (`PageQuery`), regras de domínio e
     mapeamento em `ErrorCategory` (`NOT_FOUND`, `CONFLICT`, `BUSINESS_RULE`, `VALIDATION`, `UNAUTHORIZED`, `FORBIDDEN`,
     `EXTERNAL_DEPENDENCY`).
   - **Segurança:** validação de entrada na borda (`@Valid` / VOs), sanitização de strings externas antes de logs e headers
     HTTP/2 e ausência de segredos ou dados sensíveis em exceções `ProblemDetail` ou trailers gRPC.

---

## 2. Ordem Canônica de Implementação (Fatias Verticais)

Execute nesta sequência para evitar retrabalho e manter o build compilando em cada etapa:

1. **Contrato IDL `.proto` (quando houver gRPC):**
   - Defina ou evolua o `.proto` em `src/main/proto/<dominio>/v1/*.proto` mantendo `option java_package` **fora** do
     `basePackage` (convenção `<empresa>.contracts.<dominio>.v1`, `ADR-001`).
   - Comece enums em `*_UNSPECIFIED = 0`, represente valores financeiros em centavos (`int64`, `ADR-002`) e nunca reuse
     tags numéricas já publicadas.
   - Gere e valide os stubs antes de codificar adaptadores: `.\gradlew.bat generateProto` (Windows) ou
     `./gradlew generateProto` (Linux/macOS).
2. **Migration Flyway imutável:**
   - Crie a próxima versão sequencial `src/main/resources/db/migration/V<N>__<descricao>.sql` com constraints (`CHECK`,
     `UNIQUE`, `NOT NULL`) e índices adequados à ordenação/filtro.
   - Em serviços derivados deste template que preservaram a `V1` de exemplo em banco já inicializado: use `V2` para
     `DROP` das tabelas de exemplo e `V3` para o schema real (`V1` só deve ser substituída diretamente quando o banco
     ainda não foi inicializado).
3. **Core puro (`<modulo>/domain/` e `<modulo>/application/`):**
   - Modele VOs (`@JvmInline value class`), agregados, políticas/domain services (se multi-agregado), eventos e
     `DomainException` em `domain/` (mensagens em `pt-BR`, zero Spring/JPA/Jackson/Protobuf).
   - Crie `ports/in` (`*InputPort`, `*Command`, `*Query`, `*Result`), `ports/out` (`*Port`) e `*UseCase` em `application/`
     sem `@Service`, `@Component` nem `@Transactional`.
   - Use `TransactionPort.execute { ... }` apenas para delimitar persistência local — **nunca** execute I/O remoto
     (gRPC/HTTP) dentro de transação JDBC (`ADR-003`).
4. **Adaptadores secundários (`<modulo>/driven/`):**
   - **PostgreSQL (`driven/postgres/`):** `@Entity` deve ser `class` mutável terminada em `Entity` (nunca `data class`),
     com `@Version var version: Long? = null` e mapeamento em `driven/postgres/mappers/*Mapper.kt`.
   - **Cliente gRPC (`driven/grpc/`):** aplique `.withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)`, envolva a
     chamada com `CircuitBreaker` (`Resilience4j`, `disable-thread-pool: true` e `disable-time-limiter: true`)
     registrando apenas falhas de infraestrutura (`record-exceptions`) e ignorando erros de negócio/validação
     (`ignore-exceptions`), e traduza `StatusRuntimeException` na fronteira.
5. **Adaptadores primários (`<modulo>/driver/`):**
   - **REST (`driver/web/`):** declare rotas, `@Tag`, `@Operation`, `@ApiResponses` e `@Valid` na interface
     `<modulo>/driver/web/openapi/*OpenApi.kt` (`ADR-005`) e mantenha `*Controller.kt` apenas delegando para
     `*InputPort`.
   - **gRPC Server (`driver/grpc/`):** implemente `BindableService` em `driver/grpc/services/*GrpcService.kt`, valide e
     normalize entrada via `..mappers..`, verifique `Context.current().isCancelled` em streams e deixe `DomainException`
     / `IllegalArgumentException` propagarem para o `GlobalGrpcExceptionHandler`.
6. **Wiring e configuração (`<modulo>/config/` + `application.yaml`):**
   - Registre `UseCase`s e adaptadores em `<modulo>/config/beans/*BeanConfig.kt` e propriedades em
     `<modulo>/config/properties/*Properties.kt` (`@Validated`).
   - Em construtores Kotlin de componentes com `@Value`, use **`@param:Value(...)`** para atender a regra
     `noFieldInjection` do `HexagonalArchitectureTest`.
   - Configure `spring.grpc.client.channel.<nome>.target` e a instância em `resilience4j.circuitbreaker.instances.<nome>`
     no `application.yaml` (quando houver cliente gRPC).
7. **Pirâmide de testes (7 camadas):**
   - **Unitários (Core):** `<modulo>/domain/` e `<modulo>/application/` com Fakes em memória (sem Spring).
   - **Web Slices:** `<modulo>/driver/web/` com `@WebMvcTest` + `MockMvcTester` + Fakes das `InputPort`s + matriz RFC
     9457.
   - **gRPC Stubs In-Process:** `<modulo>/driver/grpc/` e `<modulo>/driven/grpc/` com `InProcessServerBuilder` (deadlines,
     Circuit Breaker, `Status` + trailers `Metadata`).
   - **Persistência (`@DataJpaTest`):** `<modulo>/driven/postgres/` contra PostgreSQL 18.4 real + Flyway.
   - **ArchUnit:** validar `HexagonalArchitectureTest` após qualquer nova classe ou pacote.
   - **Integração (`integration/` / `performance/`):** `@SpringBootTest` + `@AutoConfigureTestGrpcTransport` +
     `StatementInspector` para orçamentos SQL e ausência de N+1.
   - **E2E real (`e2e/`):** `@SpringBootTest(RANDOM_PORT)` + `@LocalGrpcServerPort` cobrindo o fluxo HTTP + gRPC HTTP/2
     crítico quando aplicável.
8. **Documentação viva e verificação completa:**
   - Atualize contratos e diagramas em `docs/endpoints/`, `docs/arquitetura/` e `docs/decisoes/` (quando houver decisão
     nova).
   - Execute `.\gradlew.bat check --rerun-tasks` (Windows) ou `./gradlew check --rerun-tasks` (Linux/macOS) garantindo 0
     falhas e 0 warnings antes de encerrar.

---

## 3. Prompts Sugeridos para Agentes de IA

### Cenário A — Acabou de clonar o quickstart e já tem um PRD / Design Doc de serviço novo

```text
Leia AGENTS.md, docs/template-bootstrap.md e docs/fluxo-demandas-e-features.md.

Quero inicializar este template para o novo serviço abaixo e implementar a primeira entrega:
- Nome do projeto: <meu-servico-grpc>
- Group Maven / basePackage: <com.empresa> / <com.empresa.meuservico>
- Pacote IDL .proto: <com.empresa.contracts.meuservico.v1>
- Estratégia para migrations de exemplo (`V1`): <substituir V1 diretamente | manter V1 + criar V2 drop + V3 schema real>

PRD / Design Doc / História:
<COLE AQUI O CONTEXTO DA DEMANDA>

Se houver ambiguidades de contrato, erros ou limites operacionais, liste as perguntas objetivas antes de codificar.
Depois da confirmação, aplique o bootstrap de Dia 0, implemente a demanda seguindo a arquitetura hexagonal e a pirâmide de 7 camadas de testes e valide tudo com `./gradlew check --rerun-tasks` (ou `.\gradlew.bat check --rerun-tasks`).
```

### Cenário B — Serviço já inicializado recebendo nova Feature / História (`Dia 1+`)

```text
Leia AGENTS.md e docs/fluxo-demandas-e-features.md e implemente a demanda abaixo no padrão deste repositório:

<COLE AQUI A HISTÓRIA, FEATURE OU DESIGN DOC>

Garanta conformidade com HexagonalArchitectureTest, deadlines/Circuit Breaker para eventuais chamadas gRPC externas, cobertura nas camadas aplicáveis da pirâmide de testes e validação final via `./gradlew check --rerun-tasks` (ou `.\gradlew.bat check --rerun-tasks`).
```
