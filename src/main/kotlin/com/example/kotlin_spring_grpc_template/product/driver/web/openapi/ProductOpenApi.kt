package com.example.kotlin_spring_grpc_template.product.driver.web.openapi

import com.example.kotlin_spring_grpc_template.product.driver.web.dto.request.CreateProductWebRequest
import com.example.kotlin_spring_grpc_template.product.driver.web.dto.response.ProductWebResponse
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageResult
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
import org.springframework.web.bind.annotation.RequestParam
import java.util.UUID
import io.swagger.v3.oas.annotations.parameters.RequestBody as SwaggerRequestBody

/**
 * Contrato HTTP e OpenAPI/Swagger do módulo `product`, implementado por `ProductController`.
 *
 * Concentra rotas, validação de borda e documentação para que a controller contenha apenas a delegação às
 * `InputPort`s (ver ADR-005). Fica em `driver/web/openapi/` e não em `driver/web/controllers/` porque o
 * `HexagonalArchitectureTest` exige `@RestController` e sufixo `Controller` em tudo que está nesse último pacote.
 *
 * Os `@ExampleObject` de erro são texto estático e devem ser mantidos manualmente em sincronia com o JSON produzido
 * por `config/web/GlobalExceptionHandler`. O `@Tag` é descoberto automaticamente pelo Springdoc a partir desta interface.
 */
@Tag(
    name = "Produtos (REST)",
    description = "Endpoints REST do catálogo de produtos para comparação direta com o serviço gRPC",
)
@RequestMapping("/api/v1/products", produces = [MediaType.APPLICATION_JSON_VALUE])
interface ProductOpenApi {

    @PostMapping(consumes = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Criar produto via REST",
        description = "Cadastra um produto no catálogo acionando o mesmo caso de uso (`CreateProductInputPort`) exposto pelo RPC `CreateProduct`.",
    )
    @ApiResponses(
        value = [
            ApiResponse(
                responseCode = "201",
                description = "Produto criado com sucesso.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = Schema(implementation = ProductWebResponse::class),
                    ),
                ],
            ),
            ApiResponse(
                responseCode = "400",
                description = "Erro de validação nos dados informados ou categoria/invariante de domínio inválida.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = Schema(implementation = ProblemDetail::class),
                        examples = [
                            ExampleObject(
                                name = "Erro de validação",
                                summary = "Payload com campos inválidos (Bean Validation)",
                                value = """
                                    {
                                      "type": "urn:problem:validation_error",
                                      "title": "Erro de validação",
                                      "status": 400,
                                      "detail": "Os dados enviados contêm erros de validação.",
                                      "instance": "/api/v1/products",
                                      "errorCode": "VALIDATION_ERROR",
                                      "category": "VALIDATION",
                                      "fields": {
                                        "sku": "O SKU é obrigatório.",
                                        "priceInCents": "O preço em centavos não pode ser negativo."
                                      },
                                      "timestamp": "2026-12-13T06:30:00Z"
                                    }
                                """,
                            ),
                            ExampleObject(
                                name = "Categoria inválida",
                                summary = "Categoria não suportada pelo catálogo",
                                value = """
                                    {
                                      "type": "urn:problem:invalid_product_category",
                                      "title": "Bad Request",
                                      "status": 400,
                                      "detail": "Categoria de produto inválida: 'GAMES'. Valores aceitos: ELECTRONICS, BOOKS, HOME, OTHER.",
                                      "instance": "/api/v1/products",
                                      "errorCode": "INVALID_PRODUCT_CATEGORY",
                                      "category": "VALIDATION",
                                      "timestamp": "2026-12-13T06:30:00Z"
                                    }
                                """,
                            ),
                        ],
                    ),
                ],
            ),
            ApiResponse(
                responseCode = "409",
                description = "Conflito: já existe um produto cadastrado com o SKU informado.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = Schema(implementation = ProblemDetail::class),
                        examples = [
                            ExampleObject(
                                name = "SKU duplicado",
                                value = """
                                    {
                                      "type": "urn:problem:duplicate_sku",
                                      "title": "Conflict",
                                      "status": 409,
                                      "detail": "Já existe um produto cadastrado com o SKU 'WEB-GRPC-01'.",
                                      "instance": "/api/v1/products",
                                      "errorCode": "DUPLICATE_SKU",
                                      "category": "CONFLICT",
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
    fun create(
        @SwaggerRequestBody(description = "Dados do produto a ser criado no catálogo.", required = true)
        @Valid
        @RequestBody
        request: CreateProductWebRequest,
    ): ResponseEntity<ProductWebResponse>

    @GetMapping("/{id}")
    @Operation(
        summary = "Consultar produto por UUID via REST",
        description = "Recupera os dados atuais de um produto do catálogo a partir de seu identificador UUID.",
    )
    @ApiResponses(
        value = [
            ApiResponse(
                responseCode = "200",
                description = "Produto encontrado com sucesso.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = Schema(implementation = ProductWebResponse::class),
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
                description = "Produto não encontrado no catálogo.",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = Schema(implementation = ProblemDetail::class),
                        examples = [
                            ExampleObject(
                                name = "Produto inexistente",
                                value = """
                                    {
                                      "type": "urn:problem:product_not_found",
                                      "title": "Not Found",
                                      "status": 404,
                                      "detail": "Produto com identificador '550e8400-e29b-41d4-a716-446655440000' não foi encontrado no catálogo.",
                                      "instance": "/api/v1/products/550e8400-e29b-41d4-a716-446655440000",
                                      "errorCode": "PRODUCT_NOT_FOUND",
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
            description = "Identificador único (UUID) do produto.",
            example = "550e8400-e29b-41d4-a716-446655440000",
            required = true,
        )
        @PathVariable("id")
        id: UUID,
    ): ResponseEntity<ProductWebResponse>

    @GetMapping
    @Operation(
        summary = "Listar produtos paginados via REST",
        description = "Retorna uma página de produtos do catálogo com filtro opcional por categoria.",
    )
    @ApiResponses(
        value = [
            // Sem `content` de propósito: declarar `Schema(implementation = PageResult::class)` apagaria o tipo
            // genérico e o Springdoc deixaria de publicar `PageResultProductWebResponse` com `ProductWebResponse`.
            ApiResponse(
                responseCode = "200",
                description = "Página de produtos retornada com sucesso.",
            ),
            ApiResponse(
                responseCode = "400",
                description = "Categoria inválida ou parâmetros de paginação fora dos limites permitidos (`page` em `0..10000`, `size` em `1..100` e deslocamento `page * size <= 100000`).",
                content = [
                    Content(
                        mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        schema = Schema(implementation = ProblemDetail::class),
                        examples = [
                            ExampleObject(
                                name = "Paginação inválida",
                                value = """
                                    {
                                      "type": "urn:problem:invalid_argument",
                                      "title": "Parâmetro inválido",
                                      "status": 400,
                                      "detail": "O tamanho da página deve estar entre 1 e 100.",
                                      "instance": "/api/v1/products",
                                      "errorCode": "INVALID_ARGUMENT",
                                      "category": "VALIDATION",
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
    fun list(
        @Parameter(
            description = "Filtro opcional por categoria do produto.",
            example = "BOOKS",
            schema = Schema(allowableValues = ["ELECTRONICS", "BOOKS", "HOME", "OTHER"]),
        )
        @RequestParam("category", required = false)
        category: String?,
        @Parameter(
            description = "Índice da página (inicia em 0, máximo 10000 com offset máximo 100000).",
            example = "0",
            // `type` explícito: ao informar `schema` em `@Parameter`, o Springdoc deixa de inferir `Int` e publica `string`.
            schema = Schema(type = "integer", format = "int32", defaultValue = "0", minimum = "0", maximum = "10000"),
        )
        @RequestParam("page", defaultValue = "0")
        page: Int,
        @Parameter(
            description = "Quantidade de itens por página (entre 1 e 100).",
            example = "20",
            schema = Schema(type = "integer", format = "int32", defaultValue = "20", minimum = "1", maximum = "100"),
        )
        @RequestParam("size", defaultValue = "20")
        size: Int,
    ): ResponseEntity<PageResult<ProductWebResponse>>
}
