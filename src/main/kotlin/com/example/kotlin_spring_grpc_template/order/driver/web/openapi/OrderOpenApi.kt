package com.example.kotlin_spring_grpc_template.order.driver.web.openapi

import com.example.kotlin_spring_grpc_template.order.driver.web.dto.request.PlaceOrderWebRequest
import com.example.kotlin_spring_grpc_template.order.driver.web.dto.response.OrderWebResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import java.util.UUID
import io.swagger.v3.oas.annotations.parameters.RequestBody as SwaggerRequestBody

/**
 * Contrato HTTP e OpenAPI/Swagger do módulo `order`, implementado por `OrderController`.
 *
 * Concentra rotas, validação de borda e documentação para que a controller contenha apenas a delegação às
 * `InputPort`s (ver ADR-005). Fica em `driver/web/openapi/` porque `driver/web/controllers/` só admite
 * `@RestController` com sufixo `Controller` (`HexagonalArchitectureTest`).
 *
 * Os erros `404`, `422` e `503` de `place` vêm do catálogo via gRPC e são traduzidos pelo `ProductCatalogGrpcAdapter`
 * e pelo `GlobalExceptionHandler`. Os `@ExampleObject` são texto estático e devem ser mantidos manualmente em
 * sincronia com esse JSON. O `@Tag` é descoberto automaticamente pelo Springdoc a partir desta interface.
 */
@Tag(
    name = "Pedidos (REST -> gRPC Client)",
    description = "Endpoints REST de pedidos que reservam estoque no catálogo exclusivamente via gRPC Client",
)
@RequestMapping("/api/v1/orders", produces = [MediaType.APPLICATION_JSON_VALUE])
interface OrderOpenApi {

    @PostMapping(consumes = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Criar pedido via REST (dispara gRPC ReserveStock)",
        description = "Reserva estoque no módulo de produtos via cliente gRPC (`ProductCatalogService/ReserveStock`, com deadline configurado) fora da transação local e persiste o pedido confirmado.",
    )
    @ApiResponses(
        value = [
            ApiResponse(
                responseCode = "201",
                description = "Pedido criado e confirmado após reserva de estoque via gRPC.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = Schema(implementation = OrderWebResponse::class),
                    ),
                ],
            ),
            ApiResponse(
                responseCode = "400",
                description = "Erro de validação nos dados informados ou parâmetro inválido.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = Schema(implementation = ProblemDetail::class),
                        examples = [
                            ExampleObject(
                                name = "Erro de validação",
                                value = """
                                    {
                                      "type": "urn:problem:validation_error",
                                      "title": "Erro de validação",
                                      "status": 400,
                                      "detail": "Os dados enviados contêm erros de validação.",
                                      "instance": "/api/v1/orders",
                                      "errorCode": "VALIDATION_ERROR",
                                      "category": "VALIDATION",
                                      "fields": {
                                        "productId": "O identificador do produto (productId) é obrigatório.",
                                        "quantity": "A quantidade deve ser no mínimo 1."
                                      },
                                      "timestamp": "2026-12-13T06:30:00Z"
                                    }
                                """,
                            ),
                        ],
                    ),
                ],
            ),
            ApiResponse(
                responseCode = "404",
                description = "Produto não encontrado no serviço de catálogo via gRPC.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = Schema(implementation = ProblemDetail::class),
                        examples = [
                            ExampleObject(
                                name = "Produto ausente no catálogo",
                                value = """
                                    {
                                      "type": "urn:problem:catalog_product_not_found",
                                      "title": "Not Found",
                                      "status": 404,
                                      "detail": "Produto com identificador '550e8400-e29b-41d4-a716-446655440000' não foi encontrado no catálogo.",
                                      "instance": "/api/v1/orders",
                                      "errorCode": "CATALOG_PRODUCT_NOT_FOUND",
                                      "category": "NOT_FOUND",
                                      "timestamp": "2026-12-13T06:30:00Z"
                                    }
                                """,
                            ),
                        ],
                    ),
                ],
            ),
            ApiResponse(
                responseCode = "422",
                description = "Regra de negócio violada: estoque insuficiente retornado pelo catálogo via gRPC.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = Schema(implementation = ProblemDetail::class),
                        examples = [
                            ExampleObject(
                                name = "Estoque insuficiente",
                                value = """
                                    {
                                      "type": "urn:problem:order_insufficient_stock",
                                      "title": "Unprocessable Content",
                                      "status": 422,
                                      "detail": "Estoque insuficiente para o produto '550e8400-e29b-41d4-a716-446655440000': solicitado=50, disponível=7.",
                                      "instance": "/api/v1/orders",
                                      "errorCode": "ORDER_INSUFFICIENT_STOCK",
                                      "category": "BUSINESS_RULE",
                                      "timestamp": "2026-12-13T06:30:00Z"
                                    }
                                """,
                            ),
                        ],
                    ),
                ],
            ),
            ApiResponse(
                responseCode = "503",
                description = "Serviço de catálogo indisponível, conflito concorrente `ABORTED` ou deadline gRPC excedido.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = Schema(implementation = ProblemDetail::class),
                        examples = [
                            ExampleObject(
                                name = "Catálogo indisponível",
                                value = """
                                    {
                                      "type": "urn:problem:catalog_service_unavailable",
                                      "title": "Service Unavailable",
                                      "status": 503,
                                      "detail": "Serviço de catálogo indisponível no momento ao reservar estoque via gRPC.",
                                      "instance": "/api/v1/orders",
                                      "errorCode": "CATALOG_SERVICE_UNAVAILABLE",
                                      "category": "EXTERNAL_DEPENDENCY",
                                      "timestamp": "2026-12-13T06:30:00Z"
                                    }
                                """,
                            ),
                        ],
                    ),
                ],
            ),
        ],
    )
    fun place(
        @SwaggerRequestBody(description = "Produto e quantidade desejada para o pedido.", required = true)
        @Valid
        @RequestBody
        request: PlaceOrderWebRequest,
    ): ResponseEntity<OrderWebResponse>

    @GetMapping("/{id}")
    @Operation(
        summary = "Consultar pedido por UUID",
        description = "Recupera um pedido persistido a partir de seu identificador UUID.",
    )
    @ApiResponses(
        value = [
            ApiResponse(
                responseCode = "200",
                description = "Pedido encontrado com sucesso.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = Schema(implementation = OrderWebResponse::class),
                    ),
                ],
            ),
            ApiResponse(
                responseCode = "400",
                description = "Identificador UUID informado em formato inválido.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = Schema(implementation = ProblemDetail::class),
                    ),
                ],
            ),
            ApiResponse(
                responseCode = "404",
                description = "Pedido não encontrado.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = Schema(implementation = ProblemDetail::class),
                        examples = [
                            ExampleObject(
                                name = "Pedido inexistente",
                                value = """
                                    {
                                      "type": "urn:problem:order_not_found",
                                      "title": "Not Found",
                                      "status": 404,
                                      "detail": "Pedido com identificador '9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d' não foi encontrado.",
                                      "instance": "/api/v1/orders/9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
                                      "errorCode": "ORDER_NOT_FOUND",
                                      "category": "NOT_FOUND",
                                      "timestamp": "2026-12-13T06:30:00Z"
                                    }
                                """,
                            ),
                        ],
                    ),
                ],
            ),
        ],
    )
    fun getById(
        @Parameter(
            description = "Identificador único (UUID) do pedido.",
            example = "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
            required = true,
        )
        @PathVariable("id")
        id: UUID,
    ): ResponseEntity<OrderWebResponse>
}
