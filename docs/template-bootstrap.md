# Bootstrap de Novo Serviço (`Dia 0`) — `kotlin-spring-grpc-template`

Roteiro operacional para engenheiros e agentes de IA (**Antigravity**, **OpenAI Codex**, **Cursor** e **Claude Code**)
inicializarem um novo microsserviço após criar o repositório via **Use this template** ou `git clone`.

> **Descoberta de instruções:** o template utiliza exclusivamente [AGENTS.md](../AGENTS.md) na raiz (sem `CLAUDE.md`).
> Se você estiver usando **Claude Code** e o ambiente não importar `AGENTS.md` automaticamente, peça explicitamente no
> primeiro comando: `Leia AGENTS.md e ...`.

> Os módulos `product` e `order` presentes neste repositório são **exemplos de referência do quickstart**. Execute este
> roteiro para substituí-los pelo domínio real do serviço mantendo a base arquitetural, as regras do ArchUnit e a
> pirâmide de testes. Para entregas seguintes (`Dia 1+` com PRD, Design Doc, Feature ou História), consulte
> [fluxo-demandas-e-features.md](fluxo-demandas-e-features.md).

---

## 1. Dados a Definir Antes de Começar

Antes de renomear pacotes ou remover exemplos, confirme estes parâmetros com o time ou usuário:

| Item                                                             | Exemplo neste template                    | Exemplo no novo serviço            |
|:-----------------------------------------------------------------|:------------------------------------------|:-----------------------------------|
| Nome do projeto (`rootProject.name` / `spring.application.name`) | `kotlin-spring-grpc-template`             | `billing-grpc-service`             |
| Grupo Maven (`group` em `build.gradle.kts`)                      | `com.example`                             | `com.empresa`                      |
| Pacote base (`basePackage`)                                      | `com.example.kotlin_spring_grpc_template` | `com.empresa.billing`              |
| Pacote Java externo dos contratos `.proto` (`ADR-001`)           | `com.example.contracts.product.v1`        | `com.empresa.contracts.billing.v1` |
| Primeiro(s) Bounded Context(s) (`<modulo>`)                      | `product`, `order`                        | `invoice`, `payment`               |
| Nome do banco em `compose.yaml` (se aplicável)                   | `mydatabase`                              | `billing_db`                       |

---

## 2. Base Fixa do Template (Manter)

Preserva as decisões transversais, a governança arquitetural e o setup de build/infraestrutura:

- **Kernel compartilhado:** `src/main/kotlin/<basePackage>/shared/` (`DomainException.kt`, `ErrorCategory.kt`,
  `EntityId.kt`, `PageQuery.kt`, `PageResult.kt`, `TransactionPort.kt`).
- **Configuração transversal e perfil de produção:** `src/main/kotlin/<basePackage>/config/`
  (`GlobalExceptionHandler.kt`, `HttpSecurityHeadersFilter.kt`, `RequestBodySizeLimitFilter.kt`,
  `GlobalGrpcExceptionHandler.kt`, `SpringTransactionAdapter.kt`, `OpenApiConfig.kt`), seus testes em
  `src/test/kotlin/<basePackage>/config/` e `src/main/resources/application-prod.yaml`.
- **Governança ArchUnit:** `src/test/kotlin/<basePackage>/architecture/HexagonalArchitectureTest.kt` (altere **apenas**
  a declaração `package` na linha 1; preserve integralmente as regras da suíte).
- **Banco de testes, container e CI/CD:** `src/test/kotlin/<basePackage>/TestcontainersConfiguration.kt`,
  `build.gradle.kts`, `compose.yaml`, `Dockerfile`, `.dockerignore`, `.github/` (workflows e `deploy-modules.json`),
  `gradle/`, `gradlew`, `gradlew.bat`, `.sdkmanrc`, `.gitattributes`, `.gitignore` e `AGENTS.md`.
- **Documentação normativa reutilizável:** [TEMPLATE_HEXA_ARCHITECTURE.md](arquitetura/TEMPLATE_HEXA_ARCHITECTURE.md),
  [explicit-architecture-onion.png](arquitetura/explicit-architecture-onion.png),
  [docs/decisoes/](decisoes/) (`ADR-001` a `ADR-005`) e [docs/padroes/](padroes/).

---

## 3. Exemplos do Quickstart para Remover ou Substituir

Remova os artefatos de exemplo abaixo **antes** de consolidar o novo serviço:

- **Módulos de exemplo:** pacotes `product` e `order` inteiros em `src/main/kotlin/<basePackage>/` e
  `src/test/kotlin/<basePackage>/`.
- **Testes acoplados aos exemplos:**
    - `src/test/kotlin/<basePackage>/integration/ProductGrpcAndOrderIntegrationTest.kt`
    - `src/test/kotlin/<basePackage>/performance/PerformanceGuardTest.kt`
    - `src/test/kotlin/<basePackage>/performance/PerformanceBaselineBenchmarkTest.kt`
    - `src/test/kotlin/<basePackage>/e2e/OrderAndCatalogE2EIT.kt`
  > Substitua por equivalentes do novo domínio mantendo as mesmas camadas da pirâmide.
- **Contrato gRPC de exemplo:** `src/main/proto/product/v1/product_catalog.proto`.
- **Instância Resilience4j de exemplo:** bloco `resilience4j.circuitbreaker.instances.product-catalog` em
  `src/main/resources/application.yaml` (remova ou substitua pela instância do novo cliente externo, mantendo as flags
  globais `spring.cloud.circuitbreaker.resilience4j.disable-thread-pool: true` e `disable-time-limiter: true`).
- **Migration inicial de exemplo (`V1`):** `src/main/resources/db/migration/V1__create_products_and_orders.sql`:
  - **Fluxo padrão quando a `V1` já foi aplicada ou preservada:** mantenha `V1__create_products_and_orders.sql` imutável,
    crie `V2__drop_template_examples.sql` (`DROP TABLE IF EXISTS orders, products;`) para remover os exemplos e crie
    `V3__<schema_real>.sql` para as tabelas do serviço real.
  - **Alternativa em Dia 0 limpo (antes de subir qualquer banco):** substitua `V1__create_products_and_orders.sql`
    diretamente pela `V1` do domínio real.
- **Documentação e coleção de exemplo:**
    - `docs/endpoints/grpc-product-catalog.md`
    - `docs/endpoints/rest-api.md`
    - `docs/arquitetura/visao-geral-hexagonal.md`
    - `docs/collection/bruno-collection/demo-spring-grpc.zip`
- **Histórico da construção deste template (limpeza de contexto):**
    - Zere ou substitua `tasks/plan.md` e `tasks/todo.md` pelas tarefas iniciais do novo serviço.
    - Remova ou zere `PERF.md` até coletar baselines reais dos fluxos do novo domínio (evita confundir agentes de IA com
      métricas de `Product`/`Order`).

---

## 4. Passo a Passo de Execução (`Dia 0`)

1. **Identidade do projeto e configuração base:**
    - Atualize `rootProject.name` em `settings.gradle.kts`.
    - Atualize `group` em `build.gradle.kts`.
    - Atualize `spring.application.name`, canais clientes gRPC (`spring.grpc.client.channel.<nome>.target`), blocos em
      `resilience4j.circuitbreaker.instances.<nome>` e propriedades específicas em `src/main/resources/application.yaml`.
    - Atualize os módulos em `.github/deploy-modules.json` substituindo `product` e `order` pelos Bounded Contexts do
      serviço e configure os Environment secrets (`staging` / `production`) conforme [ci-cd-e-branches.md](ci-cd-e-branches.md).
    - Ajuste `POSTGRES_DB` em `compose.yaml` (opcional, recomendado para ambientes locais distintos).
2. **Renomeação do pacote raiz e classes principais:**
    - Mova os pacotes de `com.example.kotlin_spring_grpc_template` para `<basePackage>` em `src/main/kotlin` e
      `src/test/kotlin`.
    - Renomeie `KotlinSpringGrpcTemplateApplication.kt`, `TestKotlinSpringGrpcTemplateApplication.kt` e
      `KotlinSpringGrpcTemplateApplicationTests.kt` para nomes coerentes com o novo serviço.
    - Atualize o título, descrição e metadados do Swagger em `OpenApiConfig.kt`.
3. **Atualização do ArchUnit:**
    - Em `HexagonalArchitectureTest.kt`, altere apenas a linha 1 (`package <basePackage>.architecture`).
4. **Criação do primeiro Bounded Context (`<modulo>`):**
    - Crie o contrato `.proto` em `src/main/proto/<dominio>/v1/*.proto` definindo `option java_package` **fora** do
      `<basePackage>` (conforme `ADR-001`).
    - Defina as migrations Flyway do domínio: mantendo `V1` de exemplo, crie `V2__drop_template_examples.sql` e
      `V3__<schema_real>.sql` (ou, antes de inicializar qualquer banco, substitua `V1` diretamente pelo schema real).
    - Implemente o módulo seguindo `<modulo>/{domain,application,driver,driven,config}` (ver regras em
      [AGENTS.md](../AGENTS.md), [fluxo-demandas-e-features.md](fluxo-demandas-e-features.md) e exemplos de estilo em
      [padroes-kotlin-spring-boot-4-e-grpc.md](padroes/padroes-kotlin-spring-boot-4-e-grpc.md)).
    - Exclua os pacotes/artefatos de exemplo listados na Seção 3.
5. **Implementação da pirâmide de testes no novo `<modulo>`:**
    - Siga a Seção 3 de [AGENTS.md](../AGENTS.md): unitários puros (`domain/` + `application/` com Fakes), Web Slices
      (`MockMvcTester`), gRPC Stubs In-Process (`InProcessServerBuilder`), slices JPA (`@DataJpaTest`), integração com
      `StatementInspector` e ao menos 1 teste E2E real HTTP + gRPC HTTP/2 (`@LocalGrpcServerPort`).
6. **Alinhamento da documentação viva:**
    - Atualize [AGENTS.md](../AGENTS.md) (Seção 1 `Visão Geral`, comandos em Seção 4 com o novo `<basePackage>` e linhas
      do
      Mapa de Contexto em Seção 5).
    - Atualize [README.md](../README.md), [docs/README.md](README.md) e os documentos em `docs/endpoints/` e
      `docs/arquitetura/` para refletirem os novos contratos e fluxos.
    - Limpe `tasks/plan.md`, `tasks/todo.md` e `PERF.md`.

---

## 5. Validação Final do Bootstrap

1. Verifique que não restaram referências antigas a `kotlin_spring_grpc_template` nem aos exemplos removidos nos
   fontes e arquivos de configuração.
2. Execute a geração Protobuf e toda a suíte de validação (`ArchUnit`, unitários, slices Web/gRPC/JPA, ITs e E2E real):

**Linux / macOS (Bash / Zsh):**

```bash
docker compose up -d
./gradlew generateProto check --rerun-tasks
```

**Windows (PowerShell):**

```powershell
docker compose up -d
.\gradlew.bat generateProto check --rerun-tasks
```

---

## 6. Prompt Sugerido para Acionar a IA após o Clone

Se você acabou de clonar este template e quer que **Antigravity**, **OpenAI Codex**, **Cursor** ou **Claude Code**
execute o Dia 0 com segurança (com ou sem um PRD / Design Doc em mãos), utilize um pedido objetivo como os modelos
abaixo:

### Bootstrap de Dia 0 (com parâmetros definidos)

```text
Leia AGENTS.md e docs/template-bootstrap.md e inicialize este repositório para o novo serviço:
- Nome do projeto: <meu-servico-grpc>
- Group Maven / basePackage: <com.empresa> / <com.empresa.meuservico>
- Pacote IDL .proto: <com.empresa.contracts.meuservico.v1>
- Primeiro Bounded Context: <modulo> (expondo gRPC/REST para <resumo curto>)
- Migrations: <manter V1 de exemplo + criar V2 drop + V3 real | substituir V1 diretamente>

Remova os exemplos `product`/`order` após criar a base do novo módulo, limpe o histórico antigo em `tasks/` e `PERF.md`, implemente os testes da pirâmide definidos em AGENTS.md e valide tudo com `./gradlew check --rerun-tasks` (ou `.\gradlew.bat check --rerun-tasks`).
```

### Clone recente já acompanhado de PRD, Design Doc ou História

Consulte os prompts prontos em [fluxo-demandas-e-features.md](fluxo-demandas-e-features.md#3-prompts-sugeridos-para-agentes-de-ia)
para combinar o bootstrap de Dia 0 com a primeira entrega do domínio.
