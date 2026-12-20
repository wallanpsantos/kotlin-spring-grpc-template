package com.example.kotlin_spring_grpc_template.product.driver.web

import com.example.kotlin_spring_grpc_template.config.web.GlobalExceptionHandler
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.CreateProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.GetProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.ListProductsInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.ListProductsQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.DuplicateSkuException
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.InvalidProductCategoryException
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.ProductNotFoundException
import com.example.kotlin_spring_grpc_template.product.driver.web.controllers.ProductController
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.assertj.MockMvcTester
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * Slice web de `ProductController` usando `MockMvcTester` (AssertJ). Como rotas, `@Valid` e
 * `@RequestParam(defaultValue = ...)` são declarados em `ProductOpenApi`, estes testes comprovam em runtime
 * que o Spring MVC herda esses mapeamentos da interface e aplica os códigos RFC 9457 do `GlobalExceptionHandler`.
 */
@WebMvcTest(ProductController::class)
@Import(GlobalExceptionHandler::class, ProductControllerTest.TestConfig::class)
class ProductControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvcTester

    @Autowired
    private lateinit var capturedListQuery: AtomicReference<ListProductsQuery?>

    @BeforeEach
    fun resetCapturedState() {
        capturedListQuery.set(null)
    }

    @Test
    fun `deve retornar 201 Created ao criar produto valido via REST`() {
        val payload = """
            {
              "sku": "WEB-GRPC-01",
              "name": "Livro Spring gRPC",
              "category": "BOOKS",
              "priceInCents": 11900,
              "currency": "BRL",
              "initialStock": 12
            }
        """.trimIndent()

        val result = mockMvc.post()
            .uri("/api/v1/products")
            .contentType(MediaType.APPLICATION_JSON)
            .content(payload)
            .exchange()

        val json = assertThat(result)
            .hasStatus(HttpStatus.CREATED)
            .bodyJson()
        json.extractingPath("$.sku").isEqualTo("WEB-GRPC-01")
        json.extractingPath("$.priceInCents").isEqualTo(11900)
        json.extractingPath("$.stockQuantity").isEqualTo(12)
    }

    @Test
    fun `deve retornar 400 Bad Request com ProblemDetail agrupando todos os campos invalidos`() {
        val invalidPayload = """
            {
              "sku": "",
              "name": "Nome\u0000Invalido",
              "category": "${"C".repeat(33)}",
              "priceInCents": -10,
              "currency": "123",
              "initialStock": -1
            }
        """.trimIndent()

        val result = mockMvc.post()
            .uri("/api/v1/products")
            .contentType(MediaType.APPLICATION_JSON)
            .content(invalidPayload)
            .exchange()

        assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val json = assertThat(result)
            .hasStatus(HttpStatus.BAD_REQUEST)
            .bodyJson()
        json.extractingPath("$.type").isEqualTo("urn:problem:validation_error")
        json.hasPath("$.title")
        json.hasPath("$.detail")
        json.hasPath("$.timestamp")
        json.extractingPath("$.errorCode").isEqualTo("VALIDATION_ERROR")
        json.extractingPath("$.category").isEqualTo("VALIDATION")
        json.extractingPath("$.fields.sku").isEqualTo(
            "O SKU deve conter apenas letras, números e hífen.; O SKU deve ter entre 3 e 64 caracteres.; O SKU é obrigatório.",
        )
        json.hasPath("$.fields.name")
        json.hasPath("$.fields.category")
        json.hasPath("$.fields.priceInCents")
        json.hasPath("$.fields.currency")
        json.hasPath("$.fields.initialStock")
    }

    @Test
    fun `deve retornar 200 OK ao consultar produto existente por UUID`() {
        val existingId = TestConfig.EXISTING_PRODUCT_ID

        val result = mockMvc.get()
            .uri("/api/v1/products/{id}", existingId)
            .exchange()

        val json = assertThat(result)
            .hasStatusOk()
            .bodyJson()
        json.extractingPath("$.id").isEqualTo(existingId.toString())
        json.extractingPath("$.sku").isEqualTo("EXIST-01")
        json.extractingPath("$.category").isEqualTo("BOOKS")
    }

    @Test
    fun `deve retornar 404 Not Found em RFC 9457 quando produto nao existir`() {
        val missingId = UUID.randomUUID()

        val result = mockMvc.get()
            .uri("/api/v1/products/{id}", missingId)
            .exchange()

        assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val json = assertThat(result)
            .hasStatus(HttpStatus.NOT_FOUND)
            .bodyJson()
        json.extractingPath("$.type").isEqualTo("urn:problem:product_not_found")
        json.hasPath("$.title")
        json.hasPath("$.detail")
        json.hasPath("$.timestamp")
        json.extractingPath("$.errorCode").isEqualTo("PRODUCT_NOT_FOUND")
        json.extractingPath("$.category").isEqualTo("NOT_FOUND")
    }

    @Test
    fun `deve retornar 400 RFC 9457 para UUID invalido no path, query param invalido, JSON malformado e categoria invalida`() {
        val invalidPathRes = mockMvc.get().uri("/api/v1/products/nao-eh-uuid").exchange()
        assertThat(invalidPathRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val invalidPathJson = assertThat(invalidPathRes).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
        invalidPathJson.extractingPath("$.errorCode").isEqualTo("INVALID_PARAMETER")
        invalidPathJson.extractingPath("$.category").isEqualTo("VALIDATION")
        invalidPathJson.hasPath("$.timestamp")

        val invalidPageTypeRes = mockMvc.get().uri("/api/v1/products?page=abc").exchange()
        assertThat(invalidPageTypeRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        assertThat(invalidPageTypeRes).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
            .extractingPath("$.errorCode").isEqualTo("INVALID_PARAMETER")

        val overflowPageRes = mockMvc.get().uri("/api/v1/products?page=21474837&size=100").exchange()
        assertThat(overflowPageRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        assertThat(overflowPageRes).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
            .extractingPath("$.errorCode").isEqualTo("INVALID_ARGUMENT")

        val malformedJsonRes = mockMvc.post()
            .uri("/api/v1/products")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{json-invalido")
            .exchange()
        assertThat(malformedJsonRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val malformedJson = assertThat(malformedJsonRes).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
        malformedJson.extractingPath("$.errorCode").isEqualTo("MALFORMED_REQUEST")
        malformedJson.extractingPath("$.category").isEqualTo("VALIDATION")
        malformedJson.hasPath("$.timestamp")

        val invalidCategoryPayload = """
            {
              "sku": "CAT-BAD-01",
              "name": "Produto",
              "category": "GAMES",
              "priceInCents": 1000,
              "currency": "BRL",
              "initialStock": 1
            }
        """.trimIndent()
        val invalidCategoryRes = mockMvc.post()
            .uri("/api/v1/products")
            .contentType(MediaType.APPLICATION_JSON)
            .content(invalidCategoryPayload)
            .exchange()
        assertThat(invalidCategoryRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        assertThat(invalidCategoryRes).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
            .extractingPath("$.errorCode").isEqualTo("INVALID_PRODUCT_CATEGORY")
    }

    @Test
    fun `deve aplicar valores padrao de paginacao herdados da interface ao listar produtos sem parametros`() {
        val result = mockMvc.get()
            .uri("/api/v1/products")
            .exchange()

        val json = assertThat(result)
            .hasStatusOk()
            .bodyJson()
        json.extractingPath("$.page").isEqualTo(0)
        json.extractingPath("$.size").isEqualTo(20)

        val query = capturedListQuery.get()
        assertNull(query?.category)
        assertEquals(0, query?.pageQuery?.page)
        assertEquals(20, query?.pageQuery?.size)
    }

    @Test
    fun `deve fazer binding de category, page e size herdados da interface ao listar produtos`() {
        val result = mockMvc.get()
            .uri("/api/v1/products?category=BOOKS&page=1&size=10")
            .exchange()

        val json = assertThat(result)
            .hasStatusOk()
            .bodyJson()
        json.extractingPath("$.page").isEqualTo(1)
        json.extractingPath("$.size").isEqualTo(10)

        val query = capturedListQuery.get()
        assertEquals("BOOKS", query?.category)
        assertEquals(1, query?.pageQuery?.page)
        assertEquals(10, query?.pageQuery?.size)
    }

    @Test
    fun `deve retornar 409 Conflict em RFC 9457 quando SKU ja estiver cadastrado ou houver conflito otimista`() {
        val duplicatePayload = """
            {
              "sku": "${TestConfig.DUPLICATE_SKU}",
              "name": "Produto Duplicado",
              "category": "BOOKS",
              "priceInCents": 11900,
              "currency": "BRL",
              "initialStock": 5
            }
        """.trimIndent()

        val duplicateResult = mockMvc.post()
            .uri("/api/v1/products")
            .contentType(MediaType.APPLICATION_JSON)
            .content(duplicatePayload)
            .exchange()

        assertThat(duplicateResult).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val duplicateJson = assertThat(duplicateResult)
            .hasStatus(HttpStatus.CONFLICT)
            .bodyJson()
        duplicateJson.extractingPath("$.errorCode").isEqualTo("DUPLICATE_SKU")
        duplicateJson.extractingPath("$.category").isEqualTo("CONFLICT")

        val optimisticPayload = """
            {
              "sku": "${TestConfig.OPTIMISTIC_CONFLICT_SKU}",
              "name": "Produto Concorrente",
              "category": "BOOKS",
              "priceInCents": 11900,
              "currency": "BRL",
              "initialStock": 5
            }
        """.trimIndent()
        val optimisticResult = mockMvc.post()
            .uri("/api/v1/products")
            .contentType(MediaType.APPLICATION_JSON)
            .content(optimisticPayload)
            .exchange()
        assertThat(optimisticResult).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        assertThat(optimisticResult).hasStatus(HttpStatus.CONFLICT).bodyJson()
            .extractingPath("$.errorCode").isEqualTo("CONCURRENCY_CONFLICT")
    }

    @Test
    fun `deve retornar 400 Bad Request para parametros de paginacao invalidos e 500 RFC 9457 seguro em erro inesperado`() {
        val sizeTooLarge = mockMvc.get().uri("/api/v1/products?size=101").exchange()
        assertThat(sizeTooLarge).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
            .extractingPath("$.errorCode").isEqualTo("INVALID_ARGUMENT")

        val negativePage = mockMvc.get().uri("/api/v1/products?page=-1").exchange()
        assertThat(negativePage).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
            .extractingPath("$.errorCode").isEqualTo("INVALID_ARGUMENT")

        val zeroSize = mockMvc.get().uri("/api/v1/products?size=0").exchange()
        assertThat(zeroSize).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
            .extractingPath("$.errorCode").isEqualTo("INVALID_ARGUMENT")

        val internalPayload = """
            {
              "sku": "${TestConfig.UNEXPECTED_ERROR_SKU}",
              "name": "Produto Interno",
              "category": "BOOKS",
              "priceInCents": 11900,
              "currency": "BRL",
              "initialStock": 5
            }
        """.trimIndent()
        val internalRes = mockMvc.post()
            .uri("/api/v1/products")
            .contentType(MediaType.APPLICATION_JSON)
            .content(internalPayload)
            .exchange()

        assertThat(internalRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val internalJson = assertThat(internalRes).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR).bodyJson()
        internalJson.extractingPath("$.errorCode").isEqualTo("INTERNAL_ERROR")
        internalJson.hasPath("$.timestamp")
        assertFalse(internalRes.response.contentAsString.contains("segredo-interno-db"))
    }

    @TestConfiguration
    class TestConfig {
        @Bean
        fun capturedListQuery(): AtomicReference<ListProductsQuery?> = AtomicReference(null)

        @Bean
        fun createProductInputPort(): CreateProductInputPort = CreateProductInputPort { command ->
            when (command.sku) {
                DUPLICATE_SKU -> throw DuplicateSkuException(command.sku)
                OPTIMISTIC_CONFLICT_SKU -> throw OptimisticLockingFailureException("versao divergente")
                UNEXPECTED_ERROR_SKU -> throw IllegalStateException("segredo-interno-db")
            }
            if (command.category !in setOf("ELECTRONICS", "BOOKS", "HOME", "OTHER")) {
                throw InvalidProductCategoryException(command.category)
            }
            ProductResult(
                id = UUID.randomUUID(),
                sku = command.sku,
                name = command.name,
                category = command.category,
                priceInCents = command.priceInCents,
                currency = command.currency,
                stockQuantity = command.initialStock,
                createdAt = Instant.parse("2026-12-13T00:00:00Z"),
            )
        }

        @Bean
        fun getProductInputPort(): GetProductInputPort = GetProductInputPort { query ->
            if (query.productId == EXISTING_PRODUCT_ID) {
                ProductResult(
                    id = EXISTING_PRODUCT_ID,
                    sku = "EXIST-01",
                    name = "Produto Existente",
                    category = "BOOKS",
                    priceInCents = 11_900L,
                    currency = "BRL",
                    stockQuantity = 10,
                    createdAt = Instant.parse("2026-12-13T00:00:00Z"),
                )
            } else {
                throw ProductNotFoundException(query.productId)
            }
        }

        @Bean
        fun listProductsInputPort(
            capturedListQuery: AtomicReference<ListProductsQuery?>,
        ): ListProductsInputPort = ListProductsInputPort { query ->
            capturedListQuery.set(query)
            PageResult(
                items = emptyList(),
                page = query.pageQuery.page,
                size = query.pageQuery.size,
                totalElements = 0L,
                totalPages = 0,
            )
        }

        companion object {
            val EXISTING_PRODUCT_ID: UUID = UUID.fromString("550e8400-e29b-41d4-a716-446655440000")
            const val DUPLICATE_SKU = "DUP-SKU-01"
            const val OPTIMISTIC_CONFLICT_SKU = "OPT-CONFLICT-01"
            const val UNEXPECTED_ERROR_SKU = "ERR-INT-01"
        }
    }
}
