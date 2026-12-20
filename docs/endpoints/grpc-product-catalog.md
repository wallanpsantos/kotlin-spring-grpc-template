# Endpoints gRPC — `product.v1.ProductCatalogService`

Documentação de contrato do servidor gRPC exposto pelo módulo `product`.

## Metadados do Serviço

- **Arquivo `.proto` (fonte da verdade):** `src/main/proto/product/v1/product_catalog.proto`
- **Pacote Protobuf:** `product.v1`
- **Pacote Java gerado:** `com.example.contracts.product.v1`
- **Implementação servidor:**
  `src/main/kotlin/com/example/kotlin_spring_grpc_template/product/driver/grpc/services/ProductGrpcService.kt`
- **Porta local padrão:** `9090` (`spring.grpc.server.port: 9090`), HTTP/2 *plaintext* em ambiente local
- **gRPC Server Reflection:** habilitado em local via `io.grpc:grpc-services` e
  `GRPC_REFLECTION_ENABLED` (`true` no perfil padrão para desenvolvimento, desabilitado por padrão em `application-prod.yaml`)
- **Limites de transporte e keepalive (`application.yaml`):**
  - `spring.grpc.server.inbound.message.max-size: 64KB` e `metadata.max-size: 8KB`
  - `spring.grpc.server.keepalive.connection`: `max-idle-time: 5m`, `max-age: 30m`, `grace-period: 15s`
  - `spring.grpc.client.channel.product-catalog.inbound`: `message.max-size: 64KB` e `metadata.max-size: 8KB`
- **Perfil de produção (`src/main/resources/application-prod.yaml`):** desabilita `Server Reflection`, reduz tracing para `0.1`, expõe apenas `/actuator/health` e documenta hooks de TLS/mTLS via Spring Boot SSL Bundles (`*.ssl.bundle`).
- **Canal nomeado de cliente configurado:** `product-catalog` → `${CATALOG_GRPC_TARGET:static://localhost:9090}` (`OrderGrpcClientProperties` validado no startup com `deadlineMs` entre `1ms` e `30000ms`)

---

## Tipos Compartilhados do Contrato

### `enum ProductCategoryProto`

| Valor                                | Tag | Mapeamento interno                                                                        |
|:-------------------------------------|:---:|:------------------------------------------------------------------------------------------|
| `PRODUCT_CATEGORY_PROTO_UNSPECIFIED` | `0` | Ausente / sem filtro (inválido em `CreateProduct`; significa "todas" em `StreamProducts`) |
| `PRODUCT_CATEGORY_PROTO_ELECTRONICS` | `1` | `ELECTRONICS`                                                                             |
| `PRODUCT_CATEGORY_PROTO_BOOKS`       | `2` | `BOOKS`                                                                                   |
| `PRODUCT_CATEGORY_PROTO_HOME`        | `3` | `HOME`                                                                                    |
| `PRODUCT_CATEGORY_PROTO_OTHER`       | `4` | `OTHER`                                                                                   |

### `message ProductGrpcResponse`

| Campo            | Tipo                   | Tag | Descrição                                           |
|:-----------------|:-----------------------|:---:|:----------------------------------------------------|
| `id`             | `string`               | `1` | UUID do produto                                     |
| `sku`            | `string`               | `2` | SKU normalizado (`^[A-Z0-9-]{3,64}$`)               |
| `name`           | `string`               | `3` | Nome do produto (máx. 160 caracteres)               |
| `category`       | `ProductCategoryProto` | `4` | Categoria do produto                                |
| `price_in_cents` | `int64`                | `5` | Preço unitário em centavos (`>= 0`)                 |
| `currency`       | `string`               | `6` | Código ISO-4217 de 3 letras maiúsculas (ex.: `BRL`) |
| `stock_quantity` | `int32`                | `7` | Quantidade atual em estoque (`>= 0`)                |
| `created_at`     | `string`               | `8` | Timestamp ISO-8601 UTC (`Instant.toString()`)       |

---

## Métodos RPC

### 1. `CreateProduct` (Unary RPC)

Cria um novo produto no catálogo.

- **Assinatura:** `rpc CreateProduct(CreateProductGrpcRequest) returns (ProductGrpcResponse)`
- **Requisição (`CreateProductGrpcRequest`):**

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

- **Regras e validações:**
    - `category` não pode ser `PRODUCT_CATEGORY_PROTO_UNSPECIFIED` e categorias desconhecidas não sofrem fallback silencioso.
    - `sku` (máx. `128` chars na borda antes da normalização) é normalizado (`trim().uppercase()`) e deve casar com `^[A-Z0-9-]{3,64}$`.
    - `name` (máx. `160` caracteres) não aceita caracteres de controle (`\u0000`, CRLF).
    - `currency` assume `"BRL"` se vier vazio e exige 3 letras ASCII ISO-4217 (`^[A-Z]{3}$`).
    - `price_in_cents` em `0..9_999_999_999_999` e `initial_stock >= 0`.
- **Erros esperados:**
    - `INVALID_ARGUMENT (3)`: categoria ausente/desconhecida, SKU inválido, nome com caracteres de controle, moeda/preço/estoque inválidos.
    - `ALREADY_EXISTS (6)` + trailer `error-code: DUPLICATE_SKU`: SKU já cadastrado.

---

### 2. `GetProduct` (Unary RPC)

Consulta um produto pelo identificador UUID.

- **Assinatura:** `rpc GetProduct(GetProductGrpcRequest) returns (ProductGrpcResponse)`
- **Requisição (`GetProductGrpcRequest`):**

```json
{
  "product_id": "550e8400-e29b-41d4-a716-446655440000"
}
```

- **Erros esperados:**
    - `INVALID_ARGUMENT (3)`: `product_id` vazio ou fora do formato UUID.
    - `NOT_FOUND (5)` + trailer `error-code: PRODUCT_NOT_FOUND`: produto não encontrado.

---

### 3. `ReserveStock` (Unary RPC)

Reserva unidades de estoque de forma atômica via `UPDATE` condicional (`stock_quantity >= quantity`, incrementando
`version` e retornando a linha atualizada com `RETURNING`) sob `TransactionPort` na tabela `products`. Também é o RPC
consumido internamente pelo módulo `order` via `ProductCatalogGrpcAdapter`.

- **Assinatura:** `rpc ReserveStock(ReserveStockGrpcRequest) returns (ProductGrpcResponse)`
- **Requisição (`ReserveStockGrpcRequest`):**

```json
{
  "product_id": "550e8400-e29b-41d4-a716-446655440000",
  "quantity": 3
}
```

- **Erros esperados:**
    - `INVALID_ARGUMENT (3)`: `product_id` inválido ou `quantity <= 0`.
    - `NOT_FOUND (5)` + trailer `error-code: PRODUCT_NOT_FOUND`: produto não encontrado.
    - `FAILED_PRECONDITION (9)` + trailer `error-code: INSUFFICIENT_STOCK`: quantidade solicitada maior que o saldo
      disponível.
    - `ABORTED (10)`: conflito de concorrência otimista (`OptimisticLockingFailureException`) — o cliente pode tentar
      novamente.

---

### 4. `StreamProducts` (Server-Streaming RPC)

Transmite produtos encontrados item a item no mesmo stream HTTP/2 (`responseObserver.onNext` para cada registro,
encerrando com `responseObserver.onCompleted`).

- **Assinatura:** `rpc StreamProducts(StreamProductsGrpcRequest) returns (stream ProductGrpcResponse)`
- **Requisição (`StreamProductsGrpcRequest`):**

```json
{
  "category_filter": "PRODUCT_CATEGORY_PROTO_ELECTRONICS",
  "max_results": 10
}
```

- **Regras:**
    - Se `category_filter` for `PRODUCT_CATEGORY_PROTO_UNSPECIFIED`, transmite produtos de todas as categorias.
    - Se `max_results <= 0`, assume padrão `20`; valores acima de `100` são limitados a `100`.
    - Ordenação crescente determinística por `(created_at, id)` via `StreamProductsInputPort` (consulta limitada sem
      `COUNT(*)`).
    - Cancelamento do cliente é verificado via `io.grpc.Context.current().isCancelled` antes da consulta e entre cada `onNext`, interrompendo o stream sem disparar `Status.INTERNAL`.

---

## Tabela de Códigos de Status e Trailers (`GlobalGrpcExceptionHandler`)

Todos os erros lançados pelos casos de uso ou pela borda gRPC são traduzidos em
`config/grpc/GlobalGrpcExceptionHandler.kt`. Descrições e mensagens registradas em log são sanitizadas (sem caracteres de controle) e limitadas a `512` caracteres no trailer `grpc-message` para evitar estouro de headers HTTP/2; no cliente (`ProductCatalogGrpcAdapter`), respostas malformadas, divergência de `productId` ou risco de overflow são convertidos em `CatalogServiceUnavailableException` (`HTTP 503`):

| Origem                                 | `io.grpc.Status`          | Trailers `Metadata`             |
|:---------------------------------------|:--------------------------|:--------------------------------|
| `ErrorCategory.NOT_FOUND`              | `NOT_FOUND` (5)           | `error-code`, `error-category`  |
| `ErrorCategory.CONFLICT`               | `ALREADY_EXISTS` (6)      | `error-code`, `error-category`  |
| `ErrorCategory.BUSINESS_RULE`          | `FAILED_PRECONDITION` (9) | `error-code`, `error-category`  |
| `ErrorCategory.VALIDATION`             | `INVALID_ARGUMENT` (3)    | `error-code`, `error-category`  |
| `ErrorCategory.UNAUTHORIZED`           | `UNAUTHENTICATED` (16)    | `error-code`, `error-category`  |
| `ErrorCategory.FORBIDDEN`              | `PERMISSION_DENIED` (7)   | `error-code`, `error-category`  |
| `ErrorCategory.EXTERNAL_DEPENDENCY`    | `UNAVAILABLE` (14)        | `error-code`, `error-category`  |
| `IllegalArgumentException`             | `INVALID_ARGUMENT` (3)    | — (descrição sanitizada/limitada) |
| `OptimisticLockingFailureException`    | `ABORTED` (10)            | —                               |
| `StatusException` / `StatusRuntimeException` | Status original preservado | Trailers originais preservados |
| Outras exceções não tratadas           | `INTERNAL` (13)           | — (sem exposição de stacktrace) |
