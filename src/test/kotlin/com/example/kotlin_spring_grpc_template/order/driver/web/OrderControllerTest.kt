package com.example.kotlin_spring_grpc_template.order.driver.web

import com.example.kotlin_spring_grpc_template.config.web.GlobalExceptionHandler
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.GetOrderInputPort
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.PlaceOrderInputPort
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.results.OrderResult
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.CatalogServiceUnavailableException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderAmountOverflowException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderCatalogProductNotFoundException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderInsufficientStockException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderNotFoundException
import com.example.kotlin_spring_grpc_template.order.driver.web.controllers.OrderController
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.assertj.MockMvcTester
import java.time.Instant
import java.util.UUID
import kotlin.test.assertFalse

/**
 * Slice web de `OrderController` usando `MockMvcTester` (AssertJ). Rotas e `@Valid` são declarados em
 * `OrderOpenApi`; estes testes comprovam a validação herdada da interface e toda a matriz RFC 9457.
 */
@WebMvcTest(OrderController::class)
@Import(GlobalExceptionHandler::class, OrderControllerTest.TestConfig::class)
class OrderControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvcTester

    @Test
    fun `deve retornar 201 Created ao criar pedido valido via REST`() {
        val productId = UUID.fromString("550e8400-e29b-41d4-a716-446655440000")
        val payload = """
            {
              "productId": "$productId",
              "quantity": 3
            }
        """.trimIndent()

        val result = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content(payload)
            .exchange()

        val json = assertThat(result)
            .hasStatus(HttpStatus.CREATED)
            .bodyJson()
        json.extractingPath("$.productId").isEqualTo(productId.toString())
        json.extractingPath("$.quantity").isEqualTo(3)
        json.extractingPath("$.unitPriceInCents").isEqualTo(11900)
        json.extractingPath("$.totalPriceInCents").isEqualTo(35700)
        json.extractingPath("$.status").isEqualTo("CONFIRMED")
    }

    @Test
    fun `deve retornar 400 Bad Request com ProblemDetail quando payload violar Bean Validation herdado da interface`() {
        val invalidPayload = """
            {
              "productId": null,
              "quantity": 0
            }
        """.trimIndent()

        val result = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content(invalidPayload)
            .exchange()

        assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val json = assertThat(result)
            .hasStatus(HttpStatus.BAD_REQUEST)
            .bodyJson()
        json.extractingPath("$.errorCode").isEqualTo("VALIDATION_ERROR")
        json.extractingPath("$.category").isEqualTo("VALIDATION")
        json.hasPath("$.fields.productId")
        json.hasPath("$.fields.quantity")

        val missingProductId = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"quantity": 100001}""")
            .exchange()
        assertThat(missingProductId).hasStatus(HttpStatus.BAD_REQUEST).bodyJson().apply {
            extractingPath("$.errorCode").isEqualTo("VALIDATION_ERROR")
            hasPath("$.fields.productId")
            hasPath("$.fields.quantity")
        }
    }

    @Test
    fun `deve retornar 400 RFC 9457 para UUID invalido no path ou JSON malformado no body`() {
        val invalidPathRes = mockMvc.get().uri("/api/v1/orders/nao-eh-uuid").exchange()
        assertThat(invalidPathRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val invalidPathJson = assertThat(invalidPathRes).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
        invalidPathJson.extractingPath("$.errorCode").isEqualTo("INVALID_PARAMETER")
        invalidPathJson.extractingPath("$.category").isEqualTo("VALIDATION")
        invalidPathJson.hasPath("$.timestamp")

        val malformedJsonRes = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{")
            .exchange()
        assertThat(malformedJsonRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        assertThat(malformedJsonRes).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
            .extractingPath("$.errorCode").isEqualTo("MALFORMED_REQUEST")

        val badUuidInBodyRes = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"productId":"nao-eh-uuid","quantity":1}""")
            .exchange()
        assertThat(badUuidInBodyRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        assertThat(badUuidInBodyRes).hasStatus(HttpStatus.BAD_REQUEST).bodyJson()
            .extractingPath("$.errorCode").isEqualTo("MALFORMED_REQUEST")
    }

    @Test
    fun `deve retornar 200 OK ao consultar pedido existente por UUID`() {
        val existingId = TestConfig.EXISTING_ORDER_ID

        val result = mockMvc.get()
            .uri("/api/v1/orders/{id}", existingId)
            .exchange()

        val json = assertThat(result)
            .hasStatusOk()
            .bodyJson()
        json.extractingPath("$.id").isEqualTo(existingId.toString())
        json.extractingPath("$.productSku").isEqualTo("WEB-GRPC-01")
        json.extractingPath("$.status").isEqualTo("CONFIRMED")
    }

    @Test
    fun `deve retornar 404 Not Found em RFC 9457 quando pedido ou produto no catalogo nao existir`() {
        val missingId = UUID.randomUUID()

        val missingOrderRes = mockMvc.get()
            .uri("/api/v1/orders/{id}", missingId)
            .exchange()

        assertThat(missingOrderRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val missingOrderJson = assertThat(missingOrderRes)
            .hasStatus(HttpStatus.NOT_FOUND)
            .bodyJson()
        missingOrderJson.extractingPath("$.errorCode").isEqualTo("ORDER_NOT_FOUND")
        missingOrderJson.extractingPath("$.category").isEqualTo("NOT_FOUND")

        val missingCatalogProductRes = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"productId":"${TestConfig.NOT_FOUND_PRODUCT_ID}","quantity":1}""")
            .exchange()
        assertThat(missingCatalogProductRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val catalogNotFoundJson = assertThat(missingCatalogProductRes)
            .hasStatus(HttpStatus.NOT_FOUND)
            .bodyJson()
        catalogNotFoundJson.extractingPath("$.errorCode").isEqualTo("CATALOG_PRODUCT_NOT_FOUND")
        catalogNotFoundJson.extractingPath("$.category").isEqualTo("NOT_FOUND")
    }

    @Test
    fun `deve retornar 422 Unprocessable Content em RFC 9457 para estoque insuficiente e overflow monetario`() {
        val payload = """
            {
              "productId": "${TestConfig.INSUFFICIENT_STOCK_PRODUCT_ID}",
              "quantity": 50
            }
        """.trimIndent()

        val result = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content(payload)
            .exchange()

        val json = assertThat(result)
            .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
            .bodyJson()
        json.extractingPath("$.errorCode").isEqualTo("ORDER_INSUFFICIENT_STOCK")
        json.extractingPath("$.category").isEqualTo("BUSINESS_RULE")

        val overflowResult = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"productId":"${TestConfig.OVERFLOW_PRODUCT_ID}","quantity":2}""")
            .exchange()
        assertThat(overflowResult).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        val overflowJson = assertThat(overflowResult)
            .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
            .bodyJson()
        overflowJson.extractingPath("$.errorCode").isEqualTo("ORDER_AMOUNT_OVERFLOW")
        overflowJson.extractingPath("$.category").isEqualTo("BUSINESS_RULE")
    }

    @Test
    fun `deve retornar 503 Service Unavailable quando catalogo indisponivel e 500 RFC 9457 seguro em erro inesperado`() {
        val payload = """
            {
              "productId": "${TestConfig.UNAVAILABLE_CATALOG_PRODUCT_ID}",
              "quantity": 1
            }
        """.trimIndent()

        val result = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content(payload)
            .exchange()

        val json = assertThat(result)
            .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
            .bodyJson()
        json.extractingPath("$.errorCode").isEqualTo("CATALOG_SERVICE_UNAVAILABLE")
        json.extractingPath("$.category").isEqualTo("EXTERNAL_DEPENDENCY")

        val internalRes = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"productId":"${TestConfig.UNEXPECTED_ERROR_PRODUCT_ID}","quantity":1}""")
            .exchange()
        assertThat(internalRes).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        assertThat(internalRes).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR).bodyJson()
            .extractingPath("$.errorCode").isEqualTo("INTERNAL_ERROR")
        assertFalse(internalRes.response.contentAsString.contains("segredo-interno-order"))
    }

    @TestConfiguration
    class TestConfig {
        @Bean
        fun placeOrderInputPort(): PlaceOrderInputPort = PlaceOrderInputPort { command ->
            when (command.productId) {
                NOT_FOUND_PRODUCT_ID ->
                    throw OrderCatalogProductNotFoundException(command.productId, null)

                INSUFFICIENT_STOCK_PRODUCT_ID ->
                    throw OrderInsufficientStockException(command.productId, "Estoque insuficiente no catálogo.")

                OVERFLOW_PRODUCT_ID ->
                    throw OrderAmountOverflowException(9_999_999_999_999L, command.quantity)

                UNAVAILABLE_CATALOG_PRODUCT_ID ->
                    throw CatalogServiceUnavailableException("Serviço de catálogo indisponível via gRPC.")

                UNEXPECTED_ERROR_PRODUCT_ID ->
                    throw IllegalStateException("segredo-interno-order")
            }
            val unitPriceInCents = 11900L
            OrderResult(
                id = UUID.randomUUID(),
                productId = command.productId,
                productSku = "WEB-GRPC-01",
                productName = "Livro Spring gRPC",
                quantity = command.quantity,
                unitPriceInCents = unitPriceInCents,
                totalPriceInCents = unitPriceInCents * command.quantity,
                currency = "BRL",
                status = "CONFIRMED",
                createdAt = Instant.parse("2026-12-13T06:30:00Z"),
            )
        }

        @Bean
        fun getOrderInputPort(): GetOrderInputPort = GetOrderInputPort { query ->
            if (query.orderId != EXISTING_ORDER_ID) {
                throw OrderNotFoundException(query.orderId)
            }
            OrderResult(
                id = EXISTING_ORDER_ID,
                productId = UUID.fromString("550e8400-e29b-41d4-a716-446655440000"),
                productSku = "WEB-GRPC-01",
                productName = "Livro Spring gRPC",
                quantity = 2,
                unitPriceInCents = 11900L,
                totalPriceInCents = 23800L,
                currency = "BRL",
                status = "CONFIRMED",
                createdAt = Instant.parse("2026-12-13T06:30:00Z"),
            )
        }

        companion object {
            val EXISTING_ORDER_ID: UUID = UUID.fromString("9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d")
            val NOT_FOUND_PRODUCT_ID: UUID = UUID.fromString("33333333-3333-4333-8333-333333333333")
            val INSUFFICIENT_STOCK_PRODUCT_ID: UUID = UUID.fromString("11111111-1111-4111-8111-111111111111")
            val OVERFLOW_PRODUCT_ID: UUID = UUID.fromString("44444444-4444-4444-8444-444444444444")
            val UNAVAILABLE_CATALOG_PRODUCT_ID: UUID = UUID.fromString("22222222-2222-4222-8222-222222222222")
            val UNEXPECTED_ERROR_PRODUCT_ID: UUID = UUID.fromString("55555555-5555-4555-8555-555555555555")
        }
    }
}
