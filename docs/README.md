# Documentação Técnica (`docs/`)

Índice central da documentação do serviço `kotlin-spring-grpc-template`. Cada subpasta agrupa um tipo específico de
conhecimento
para facilitar consultas pontuais por engenheiros e agentes de IA (sem precisar carregar todo o repositório no
contexto).

## Estrutura

- [template-bootstrap.md](template-bootstrap.md) — Roteiro de **Dia 0** (*bootstrap*) para engenheiros e agentes de IA
  derivarem um novo serviço a partir deste template.
- [fluxo-demandas-e-features.md](fluxo-demandas-e-features.md) — Playbook de **Dia 1+** para transformar PRDs,
  Design Docs, Features ou Histórias em entregas incrementais dentro da arquitetura e pirâmide de testes.

### `endpoints/` — Contratos e Interfaces de Entrada/Saída

- [grpc-product-catalog.md](endpoints/grpc-product-catalog.md) — Contrato do serviço gRPC
  `product.v1.ProductCatalogService` (Unary, Server-Streaming, mensagens Protobuf, códigos `io.grpc.Status` e trailers
  `Metadata`).
- [rest-api.md](endpoints/rest-api.md) — Rotas HTTP REST (`/api/v1/products`, `/api/v1/orders`), paginação, validações
  Bean Validation, Swagger UI, Actuator e respostas de erro RFC 9457 (`ProblemDetail`).

### `arquitetura/` — Desenho Estrutural e Fluxos

- [visao-geral-hexagonal.md](arquitetura/visao-geral-hexagonal.md) — Aplicação da *Explicit Architecture* nos Bounded
  Contexts `product` e `order`, mapeamento conceitual, diagrama de sequência ponta a ponta (REST → gRPC Client → gRPC
  Server → PostgreSQL 18.4) e resumo das regras do ArchUnit.
- [TEMPLATE_HEXA_ARCHITECTURE.md](arquitetura/TEMPLATE_HEXA_ARCHITECTURE.md) — Template normativo de referência de
  Arquitetura Hexagonal adotado no projeto.
- [explicit-architecture-onion.png](arquitetura/explicit-architecture-onion.png) — Diagrama visual de referência
  (*Explicit Architecture*: Onion + Hexagonal + DDD + Component, por Herberto Graca).

### `decisoes/` — Architecture Decision Records (ADRs)

- [ADR-001: Isolamento de contratos Protobuf fora do
  `basePackage`](decisoes/ADR-001-isolamento-contratos-protobuf-fora-base-package.md)
- [ADR-002: Representação monetária em centavos (
  `int64`)](decisoes/ADR-002-representacao-monetaria-em-centavos-int64.md)
- [ADR-003: Comunicação síncrona gRPC com deadlines fora da transação JDBC](decisoes/ADR-003-comunicacao-sincrona-grpc-com-deadlines-fora-transacao-jdbc.md)
- [ADR-004: Tradução unificada de erros para RFC 9457 e
  `io.grpc.Status`](decisoes/ADR-004-traducao-unificada-de-erros-rfc9457-e-grpc-status.md)
- [ADR-005: Contratos OpenAPI/Swagger em interfaces separadas das
  controllers](decisoes/ADR-005-contratos-openapi-em-interfaces-separadas-das-controllers.md)

### `padroes/` — Convenções de Código, Commits e Testes

- [padroes-kotlin-spring-boot-4-e-grpc.md](padroes/padroes-kotlin-spring-boot-4-e-grpc.md) — Snippets reais e convenções
  para Kotlin 2.4, Spring Boot 4.2, Hibernate 7, Spring gRPC e estratégia de testes.
- [padroes-de-commit.md](padroes/padroes-de-commit.md) — Convenção de mensagens de commit baseada em
  `iuricode/padroes-de-commits` (`:emoji: tipo(escopo opcional): descrição` em pt-BR).
- [ci-cd-e-branches.md](ci-cd-e-branches.md) — Governança de branches (`main`, `development`, Stacked PRs, `temp/*`) e
  pipelines de CI, Staging e Produção em `.github/workflows/`.

---

## Documentos na Raiz do Repositório

- [AGENTS.md](../AGENTS.md) — Regras de nível 1 e mapa de contexto para agentes de IA.
- [README.md](../README.md) — Guia didático de aprendizado de gRPC e laboratório prático com Bruno 4.2+ e Swagger UI.
- [tasks/plan.md](../tasks/plan.md) e [tasks/todo.md](../tasks/todo.md) — Plano técnico e rastreamento de entregas.
