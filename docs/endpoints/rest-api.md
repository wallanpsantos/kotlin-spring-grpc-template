# Endpoints REST — API HTTP

Documentação dos endpoints HTTP expostos pela aplicação para comparação direta com o servidor gRPC e para acionar o
fluxo cliente gRPC do módulo `order`.

## Metadados

- **Base URL local:** `http://localhost:8080`
- **Documentação interativa (Swagger UI):** `http://localhost:8080/swagger-ui.html`
- **Especificação OpenAPI JSON:** `http://localhost:8080/v3/api-docs`
- **Configuração global e enriquecimento de schema RFC 9457:** `config/openapi/OpenApiConfig.kt` (`OpenAPI` com server relativo `/` + `OpenApiCustomizer` adicionando `errorCode`, `category`, `timestamp` e `fields` em `ProblemDetail`; tags `@Tag` descobertas automaticamente nas interfaces `*OpenApi`)
- **Actuator exposto:** `/actuator/health` (com probes liveness/readiness e `show-details: never`), `/actuator/info`, `/actuator/metrics` em ambiente padrão; em produção (`SPRING_PROFILES_ACTIVE=prod` / `application-prod.yaml`), apenas `/actuator/health`, com Swagger UI e gRPC Reflection desabilitados por padrão.
- **Formato de erro padrão:** RFC 9457 (`application/problem+json`) via `config/web/GlobalExceptionHandler.kt` (`ResponseEntityExceptionHandler`), cobrindo `DomainException`, validação de borda, `INVALID_PARAMETER`, `MALFORMED_REQUEST`, `MISSING_PARAMETER`, `CONCURRENCY_CONFLICT`, `PAYLOAD_TOO_LARGE` (`413`) e `INTERNAL_ERROR` (`500` sem vazamento de detalhes).
- **Hardening HTTP global (`config/web/`):**
  - `RequestBodySizeLimitFilter.kt`: limita o corpo da requisição a **64 KiB** (`app.web.max-body-bytes: 65536`, incluindo `Transfer-Encoding: chunked`), retornando `413 Content Too Large` em RFC 9457.
  - `HttpSecurityHeadersFilter.kt`: aplica `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY` e `Referrer-Policy: no-referrer` globalmente, além de `Cache-Control: no-store` e `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` nas rotas `/api/**`.

---

## Módulo `product` (`/api/v1/products`)

- Contrato HTTP + OpenAPI:
  `src/main/kotlin/com/example/kotlin_spring_grpc_template/product/driver/web/openapi/ProductOpenApi.kt`
- Controller (`@RestController` apenas):
  `src/main/kotlin/com/example/kotlin_spring_grpc_template/product/driver/web/controllers/ProductController.kt`

### `POST /api/v1/products`

Cria um produto no catálogo acionando `CreateProductInputPort` (mesmo caso de uso do RPC `CreateProduct`).

- **Corpo da requisição:**

```json
{
  "sku": "WEB-GRPC-01",
  "name": "Livro Spring gRPC",
  "category": "BOOKS",
  "priceInCents": 11900,
  "currency": "BRL",
  "initialStock": 12
}
```

- **Validações na borda (`CreateProductWebRequest`):**
    - `sku`: obrigatório, entre 3 e 64 caracteres alfanuméricos/hífen (`^\s*[A-Za-z0-9-]+\s*$`, normalizado em maiúsculas).
    - `name`: obrigatório, máximo 160 caracteres, sem caracteres de controle (`^\P{Cntrl}+$`).
    - `category`: obrigatório, máximo 32 caracteres (`ELECTRONICS`, `BOOKS`, `HOME`, `OTHER`).
    - `priceInCents`: entre `0` e `9_999_999_999_999`.
    - `currency`: 3 letras ASCII ISO-4217 (`^[A-Za-z]{3}$`, padrão `"BRL"`).
    - `initialStock`: entre `0` e `1_000_000`.
- **Respostas:**
    - `201 Created`: retorna `ProductWebResponse`.
    - `400 Bad Request`: erro de Bean Validation (`VALIDATION_ERROR`), JSON malformado (`MALFORMED_REQUEST`) ou categoria/invariante inválida.
    - `409 Conflict`: SKU duplicado (`DUPLICATE_SKU`) ou conflito concorrente (`CONCURRENCY_CONFLICT`).
    - `413 Content Too Large`: corpo acima de `64 KiB` (`PAYLOAD_TOO_LARGE`).

### `GET /api/v1/products/{id}`

Consulta um produto por UUID.

- **Respostas:**
    - `200 OK`: retorna `ProductWebResponse`.
    - `400 Bad Request`: identificador UUID em formato inválido (`INVALID_PARAMETER`).
    - `404 Not Found`: produto inexistente (`PRODUCT_NOT_FOUND`).

### `GET /api/v1/products`

Lista produtos paginados usando o contrato puro `PageResult<ProductWebResponse>`.

- **Query params:**
    - `category` (opcional): `ELECTRONICS`, `BOOKS`, `HOME` ou `OTHER`.
    - `page` (padrão `0`): índice da página (`0..10000`, com deslocamento `page * size <= 100000`).
    - `size` (padrão `20`): tamanho da página (`1..100`).
- **Resposta (`200 OK`):**

```json
{
  "items": [
    {
      "id": "550e8400-e29b-41d4-a716-446655440000",
      "sku": "WEB-GRPC-01",
      "name": "Livro Spring gRPC",
      "category": "BOOKS",
      "priceInCents": 11900,
      "currency": "BRL",
      "stockQuantity": 12,
      "createdAt": "2026-12-13T06:00:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

---

## Módulo `order` (`/api/v1/orders`)

- Contrato HTTP + OpenAPI:
  `src/main/kotlin/com/example/kotlin_spring_grpc_template/order/driver/web/openapi/OrderOpenApi.kt`
- Controller (`@RestController` apenas):
  `src/main/kotlin/com/example/kotlin_spring_grpc_template/order/driver/web/controllers/OrderController.kt`

### `POST /api/v1/orders`

Cria um pedido após reservar estoque no módulo `product` via **gRPC Client** (`ProductCatalogGrpcAdapter` chamando
`ProductCatalogService/ReserveStock` com deadline padrão de `2000ms`).

- **Corpo da requisição:**

```json
{
  "productId": "550e8400-e29b-41d4-a716-446655440000",
  "quantity": 3
}
```

- **Validações na borda (`PlaceOrderWebRequest`):**
    - `productId`: obrigatório (UUID).
    - `quantity`: entre `1` e `100_000`.
- **Respostas:**
    - `201 Created`: retorna `OrderWebResponse` com `unitPriceInCents`, `totalPriceInCents`
      (`unitPriceInCents * quantity`) e `status: "CONFIRMED"`.
    - `400 Bad Request`: erro de validação no payload (`VALIDATION_ERROR`), JSON malformado (`MALFORMED_REQUEST`) ou parâmetro inválido (`INVALID_ARGUMENT`).
    - `404 Not Found`: produto não encontrado no catálogo via gRPC (`CATALOG_PRODUCT_NOT_FOUND`).
    - `413 Content Too Large`: corpo acima de `64 KiB` (`PAYLOAD_TOO_LARGE`).
    - `422 Unprocessable Content`: estoque insuficiente retornado pelo catálogo via gRPC (`ORDER_INSUFFICIENT_STOCK`) ou overflow no valor total (`ORDER_AMOUNT_OVERFLOW`).
    - `503 Service Unavailable`: catálogo indisponível, resposta inválida upstream, conflito `ABORTED` ou deadline gRPC excedido
      (`CATALOG_SERVICE_UNAVAILABLE`).

### `GET /api/v1/orders/{id}`

Consulta um pedido persistido por UUID.

- **Respostas:**
    - `200 OK`: retorna `OrderWebResponse`.
    - `400 Bad Request`: identificador UUID em formato inválido (`INVALID_PARAMETER`).
    - `404 Not Found`: pedido inexistente (`ORDER_NOT_FOUND`).

---

## Formato Padrão de Erro (RFC 9457 — `ProblemDetail`)

Exemplo de resposta `422 Unprocessable Content` quando o estoque é insuficiente:

```json
{
  "type": "urn:problem:order_insufficient_stock",
  "title": "Unprocessable Content",
  "status": 422,
  "detail": "Estoque insuficiente para o produto '...': solicitado=50, disponível=7.",
  "instance": "/api/v1/orders",
  "errorCode": "ORDER_INSUFFICIENT_STOCK",
  "category": "BUSINESS_RULE",
  "timestamp": "2026-12-13T06:30:00Z"
}
```

Em erros de Bean Validation (`400 Bad Request`), o objeto inclui adicionalmente a propriedade `fields` mapeando cada
campo inválido para suas mensagens em `pt-BR` (múltiplas violações no mesmo campo são ordenadas e agrupadas por `"; "`).
Falhas inesperadas retornam `500 Internal Server Error` com `errorCode: "INTERNAL_ERROR"` e mensagem genérica sem vazar
detalhes internos.
