package com.example.kotlin_spring_grpc_template.config.web

import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.GetOrderInputPort
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.PlaceOrderInputPort
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.results.OrderResult
import com.example.kotlin_spring_grpc_template.order.driver.web.controllers.OrderController
import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.assertj.MockMvcTester
import tools.jackson.databind.ObjectMapper
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@WebMvcTest(OrderController::class)
@Import(GlobalExceptionHandler::class, WebHardeningTest.TestConfig::class)
class WebHardeningTest {

    @Autowired
    private lateinit var mockMvc: MockMvcTester

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Test
    fun `deve aplicar cabecalhos de seguranca HTTP em respostas da API`() {
        val result = mockMvc.get()
            .uri("/api/v1/orders/{id}", TestConfig.EXISTING_ORDER_ID)
            .exchange()

        assertThat(result)
            .hasStatusOk()
            .containsHeader("X-Content-Type-Options")
            .containsHeader("X-Frame-Options")
            .containsHeader("Referrer-Policy")
            .containsHeader("Cache-Control")
            .containsHeader("Content-Security-Policy")
        assertThat(result).headers()
            .hasValue("X-Content-Type-Options", "nosniff")
            .hasValue("X-Frame-Options", "DENY")
            .hasValue("Referrer-Policy", "no-referrer")
            .hasValue("Cache-Control", "no-store")
            .hasValue("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'")
    }

    @Test
    fun `deve rejeitar requisicao acima de 64 KiB com 413 Content Too Large em RFC 9457 mantendo cabecalhos`() {
        val padding = " ".repeat(70_000)
        val oversizedBody = """{"productId":"550e8400-e29b-41d4-a716-446655440000","quantity":1}$padding"""

        val result = mockMvc.post()
            .uri("/api/v1/orders")
            .contentType(MediaType.APPLICATION_JSON)
            .content(oversizedBody)
            .exchange()

        assertThat(result)
            .hasStatus(HttpStatus.CONTENT_TOO_LARGE)
            .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
            .headers()
            .hasValue("X-Content-Type-Options", "nosniff")
            .hasValue("X-Frame-Options", "DENY")

        val json = assertThat(result).bodyJson()
        json.extractingPath("$.type").isEqualTo("urn:problem:payload_too_large")
        json.extractingPath("$.errorCode").isEqualTo("PAYLOAD_TOO_LARGE")
        json.extractingPath("$.category").isEqualTo("VALIDATION")
        json.hasPath("$.timestamp")
    }

    @Test
    fun `deve rejeitar corpo chunked sem Content-Length quando stream ultrapassar limite configurado`() {
        val filter = RequestBodySizeLimitFilter(objectMapper, maxBodyBytes = 128L)
        val rawRequest = MockHttpServletRequest("POST", "/api/v1/orders").apply {
            contentType = MediaType.APPLICATION_JSON_VALUE
        }
        val chunkedPayload = """{"data":"${"X".repeat(256)}"}""".toByteArray(StandardCharsets.UTF_8)
        val chunkedRequest = object : HttpServletRequestWrapper(rawRequest) {
            override fun getContentLength(): Int = -1
            override fun getContentLengthLong(): Long = -1L
            override fun getInputStream(): ServletInputStream {
                val stream = ByteArrayInputStream(chunkedPayload)
                return object : ServletInputStream() {
                    override fun read(): Int = stream.read()
                    override fun read(b: ByteArray, off: Int, len: Int): Int = stream.read(b, off, len)
                    override fun isFinished(): Boolean = stream.available() == 0
                    override fun isReady(): Boolean = true
                    override fun setReadListener(readListener: ReadListener?) = Unit
                }
            }
        }
        val response = MockHttpServletResponse()

        filter.doFilter(chunkedRequest, response, FilterChain { req: jakarta.servlet.ServletRequest, _ ->
            (req as HttpServletRequest).inputStream.readAllBytes()
        })

        assertEquals(HttpStatus.CONTENT_TOO_LARGE.value(), response.status)
        assertTrue(response.contentType.orEmpty().startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE))
        val bodyTree = objectMapper.readTree(response.contentAsString)
        assertEquals("PAYLOAD_TOO_LARGE", bodyTree.get("errorCode").asString())
        assertEquals("VALIDATION", bodyTree.get("category").asString())
    }

    @TestConfiguration
    class TestConfig {
        @Bean
        fun placeOrderInputPort(): PlaceOrderInputPort = PlaceOrderInputPort { command ->
            OrderResult(
                id = UUID.randomUUID(),
                productId = command.productId,
                productSku = "WEB-GRPC-01",
                productName = "Livro Spring gRPC",
                quantity = command.quantity,
                unitPriceInCents = 11900L,
                totalPriceInCents = 11900L * command.quantity,
                currency = "BRL",
                status = "CONFIRMED",
                createdAt = Instant.parse("2026-12-13T06:30:00Z"),
            )
        }

        @Bean
        fun getOrderInputPort(): GetOrderInputPort = GetOrderInputPort { query ->
            OrderResult(
                id = query.orderId,
                productId = UUID.fromString("550e8400-e29b-41d4-a716-446655440000"),
                productSku = "WEB-GRPC-01",
                productName = "Livro Spring gRPC",
                quantity = 1,
                unitPriceInCents = 11900L,
                totalPriceInCents = 11900L,
                currency = "BRL",
                status = "CONFIRMED",
                createdAt = Instant.parse("2026-12-13T06:30:00Z"),
            )
        }

        companion object {
            val EXISTING_ORDER_ID: UUID = UUID.fromString("9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d")
        }
    }
}
