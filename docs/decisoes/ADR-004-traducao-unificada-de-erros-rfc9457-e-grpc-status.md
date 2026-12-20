# ADR-004: Tradução unificada de erros para RFC 9457 e `io.grpc.Status`

## Status

Aceito

## Data

2026-12-13

## Contexto

O mesmo Core Hexagonal (`product`) é acionado simultaneamente por dois protocolos distintos: HTTP REST
(`ProductController`) e gRPC (`ProductGrpcService`). Além disso, `order` consome `product` via gRPC e expõe respostas
HTTP. O domínio não pode importar códigos HTTP (`HttpStatus`) nem códigos gRPC (`io.grpc.Status`), pois o
`HexagonalArchitectureTest` garante pureza total do Core e isolamento entre `config/` global e módulos de negócio.

## Decisão

1. Toda exceção de regra de negócio em `<modulo>/domain/exceptions/` estende `shared/domain/DomainException`, informando
   um `code` estável (ex.: `"INSUFFICIENT_STOCK"`) e uma `ErrorCategory` pura (`NOT_FOUND`, `CONFLICT`, `BUSINESS_RULE`,
   `VALIDATION`, `UNAUTHORIZED`, `FORBIDDEN`, `EXTERNAL_DEPENDENCY`).
2. Na borda HTTP global, `config/web/GlobalExceptionHandler` (`@RestControllerAdvice`) traduz `DomainException` para
   **RFC 9457 (`ProblemDetail`)** usando `HttpStatus.UNPROCESSABLE_CONTENT` (422, Spring Framework 7) para
   `BUSINESS_RULE` e anexando `errorCode`, `category` e `timestamp`.
3. Na borda gRPC global, `config/grpc/GlobalGrpcExceptionHandler` (bean
   `org.springframework.grpc.server.exception.GrpcExceptionHandler`) intercepta exceções lançadas pelos serviços
   `BindableService` e as traduz para `io.grpc.Status` (`NOT_FOUND`, `ALREADY_EXISTS`, `FAILED_PRECONDITION`,
   `INVALID_ARGUMENT`, `ABORTED`, `UNAVAILABLE`, `INTERNAL`) acompanhadas de trailers `Metadata` (`error-code` e
   `error-category`).
4. Na fronteira de saída do cliente gRPC (`ProductCatalogGrpcAdapter`), `StatusRuntimeException` é convertida de volta
   para exceções de domínio de `order`, mantendo o protocolo encapsulado no adaptador.

## Alternativas Consideradas

### Tratar `try/catch` manualmente em cada método de `ProductGrpcService` chamando `responseObserver.onError(...)`

- **Prós:** Explícito em cada método RPC.
- **Contras:** Duplica lógica de mapeamento de erros em todos os métodos e obrigaria `driver/grpc` a importar
  `DomainException` (o que violaria a regra `driversShouldOnlyInteractThroughInputPorts`, que proíbe `driver` de acessar
  `..domain..`).
- **Motivo da rejeição:** Violação direta das fronteiras do ArchUnit e duplicação de boilerplate.

### Retornar erro como campo `oneof` dentro de toda resposta Protobuf

- **Prós:** Evita exceções no cliente.
- **Contras:** Ignora a semântica nativa de status do gRPC usada por balanceadores de carga, observabilidade
  (Micrometer/OpenTelemetry), políticas de retry e ferramentas como Bruno/grpcurl.
- **Motivo da rejeição:** Desvia das convenções padrão do ecossistema gRPC.

## Consequências

- `ProductGrpcService` e `ProductController` permanecem limpos e 100% desacoplados de `domain`.
- Ferramentas de observabilidade e clientes gRPC recebem códigos de status padronizados e metadados estruturados
  (`error-code`) sem vazamento de stacktraces internas.
- `config/web` e `config/grpc` nunca precisam ser alterados quando novos módulos ou novas subclasses de
  `DomainException` são criados.
