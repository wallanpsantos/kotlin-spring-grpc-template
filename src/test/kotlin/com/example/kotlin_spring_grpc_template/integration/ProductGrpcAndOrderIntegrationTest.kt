package com.example.kotlin_spring_grpc_template.integration

import com.example.contracts.product.v1.CreateProductGrpcRequest
import com.example.contracts.product.v1.GetProductGrpcRequest
import com.example.contracts.product.v1.ProductCatalogServiceGrpc
import com.example.contracts.product.v1.ProductCategoryProto
import com.example.contracts.product.v1.ReserveStockGrpcRequest
import com.example.contracts.product.v1.StreamProductsGrpcRequest
import com.example.kotlin_spring_grpc_template.TestcontainersConfiguration
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.CatalogServiceUnavailableException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderCatalogProductNotFoundException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderInsufficientStockException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.grpc.Metadata
import io.grpc.Status
import io.grpc.StatusRuntimeException
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigurationProperties
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureTestGrpcTransport
@Import(TestcontainersConfiguration::class)
@ActiveProfiles("test")
class ProductGrpcAndOrderIntegrationTest {

    @Autowired
    private lateinit var productStub: ProductCatalogServiceGrpc.ProductCatalogServiceBlockingStub

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var circuitBreakerRegistry: CircuitBreakerRegistry

    @Autowired
    private lateinit var resilience4JProperties: Resilience4JConfigurationProperties

    @BeforeEach
    fun cleanDatabase() {
        jdbcTemplate.execute("TRUNCATE TABLE orders, products")
        circuitBreakerRegistry.find("product-catalog").ifPresent { it.reset() }
    }

    @Test
    fun `deve executar Unary RPC CreateProduct e GetProduct persistindo no PostgreSQL 18`() {
        val created = productStub.createProduct(
            CreateProductGrpcRequest.newBuilder()
                .setSku("GRPC-UNARY-01")
                .setName("Mouse Ergonômico gRPC")
                .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                .setPriceInCents(29_900)
                .setCurrency("BRL")
                .setInitialStock(12)
                .build(),
        )

        val fetched = productStub.getProduct(
            GetProductGrpcRequest.newBuilder()
                .setProductId(created.id)
                .build(),
        )

        assertEquals(created.id, fetched.id)
        assertEquals("GRPC-UNARY-01", fetched.sku)
        assertEquals("Mouse Ergonômico gRPC", fetched.name)
        assertEquals(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS, fetched.category)
        assertEquals(29_900L, fetched.priceInCents)
        assertEquals(12, fetched.stockQuantity)
    }

    @Test
    fun `deve executar Server-Streaming RPC StreamProducts filtrando por categoria`() {
        productStub.createProduct(
            CreateProductGrpcRequest.newBuilder()
                .setSku("STR-ELE-01")
                .setName("Teclado Mecânico")
                .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                .setPriceInCents(45_000)
                .setCurrency("BRL")
                .setInitialStock(5)
                .build(),
        )
        productStub.createProduct(
            CreateProductGrpcRequest.newBuilder()
                .setSku("STR-ELE-02")
                .setName("Monitor Ultrawide")
                .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                .setPriceInCents(240_000)
                .setCurrency("BRL")
                .setInitialStock(3)
                .build(),
        )
        productStub.createProduct(
            CreateProductGrpcRequest.newBuilder()
                .setSku("STR-BOK-01")
                .setName("Livro Protocol Buffers")
                .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_BOOKS)
                .setPriceInCents(11_000)
                .setCurrency("BRL")
                .setInitialStock(10)
                .build(),
        )

        val streamIterator = productStub.streamProducts(
            StreamProductsGrpcRequest.newBuilder()
                .setCategoryFilter(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                .setMaxResults(10)
                .build(),
        )
        val received = streamIterator.asSequence().toList()

        assertEquals(2, received.size)
        assertEquals(listOf("STR-ELE-01", "STR-ELE-02"), received.map { it.sku })
        assertTrue(received.all { it.category == ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS })
    }

    @Test
    fun `deve traduzir DomainException para Status gRPC e trailers Metadata`() {
        val notFoundException = assertThrows<StatusRuntimeException> {
            productStub.getProduct(
                GetProductGrpcRequest.newBuilder()
                    .setProductId(UUID.randomUUID().toString())
                    .build(),
            )
        }
        assertEquals(Status.Code.NOT_FOUND, notFoundException.status.code)
        assertEquals("PRODUCT_NOT_FOUND", notFoundException.trailers?.get(ERROR_CODE_KEY))
        assertEquals("NOT_FOUND", notFoundException.trailers?.get(ERROR_CATEGORY_KEY))

        val created = productStub.createProduct(
            CreateProductGrpcRequest.newBuilder()
                .setSku("ERR-DUP-01")
                .setName("Câmera Web")
                .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                .setPriceInCents(35_000)
                .setCurrency("BRL")
                .setInitialStock(2)
                .build(),
        )

        val duplicateException = assertThrows<StatusRuntimeException> {
            productStub.createProduct(
                CreateProductGrpcRequest.newBuilder()
                    .setSku("ERR-DUP-01")
                    .setName("Outra Câmera")
                    .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                    .setPriceInCents(35_000)
                    .setCurrency("BRL")
                    .setInitialStock(1)
                    .build(),
            )
        }
        assertEquals(Status.Code.ALREADY_EXISTS, duplicateException.status.code)
        assertEquals("DUPLICATE_SKU", duplicateException.trailers?.get(ERROR_CODE_KEY))
        assertEquals("CONFLICT", duplicateException.trailers?.get(ERROR_CATEGORY_KEY))

        val stockException = assertThrows<StatusRuntimeException> {
            productStub.reserveStock(
                ReserveStockGrpcRequest.newBuilder()
                    .setProductId(created.id)
                    .setQuantity(9)
                    .build(),
            )
        }
        assertEquals(Status.Code.FAILED_PRECONDITION, stockException.status.code)
        assertEquals("INSUFFICIENT_STOCK", stockException.trailers?.get(ERROR_CODE_KEY))
        assertEquals("BUSINESS_RULE", stockException.trailers?.get(ERROR_CATEGORY_KEY))
    }

    @Test
    fun `deve integrar fluxo completo REST Order para gRPC Client para gRPC Server e PostgreSQL`() {
        val createdProduct = productStub.createProduct(
            CreateProductGrpcRequest.newBuilder()
                .setSku("E2E-ORDER-01")
                .setName("Headphone Noise Cancelling")
                .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                .setPriceInCents(15_000)
                .setCurrency("BRL")
                .setInitialStock(10)
                .build(),
        )

        val orderPayload = """
            {
              "productId": "${createdProduct.id}",
              "quantity": 3
            }
        """.trimIndent()

        mockMvc.perform(
            post("/api/v1/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderPayload),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.productId").value(createdProduct.id))
            .andExpect(jsonPath("$.productSku").value("E2E-ORDER-01"))
            .andExpect(jsonPath("$.quantity").value(3))
            .andExpect(jsonPath("$.unitPriceInCents").value(15_000))
            .andExpect(jsonPath("$.totalPriceInCents").value(45_000))
            .andExpect(jsonPath("$.status").value("CONFIRMED"))

        val afterOrder = productStub.getProduct(
            GetProductGrpcRequest.newBuilder()
                .setProductId(createdProduct.id)
                .build(),
        )
        assertEquals(7, afterOrder.stockQuantity)

        val oversizedOrderPayload = """
            {
              "productId": "${createdProduct.id}",
              "quantity": 50
            }
        """.trimIndent()

        mockMvc.perform(
            post("/api/v1/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content(oversizedOrderPayload),
        )
            .andExpect(status().isUnprocessableContent)
            .andExpect(jsonPath("$.errorCode").value("ORDER_INSUFFICIENT_STOCK"))
            .andExpect(jsonPath("$.category").value("BUSINESS_RULE"))

        val missingProductOrderPayload = """
            {
              "productId": "${UUID.randomUUID()}",
              "quantity": 1
            }
        """.trimIndent()
        mockMvc.perform(
            post("/api/v1/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content(missingProductOrderPayload),
        )
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(jsonPath("$.errorCode").value("CATALOG_PRODUCT_NOT_FOUND"))
            .andExpect(jsonPath("$.category").value("NOT_FOUND"))
    }

    @Test
    fun `deve aplicar hardening HTTP integrado em parametros invalidos e payload acima de 64 KiB`() {
        mockMvc.perform(get("/api/v1/products/nao-eh-uuid"))
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(jsonPath("$.errorCode").value("INVALID_PARAMETER"))

        val hugePayload = """{"sku":"HUGE-01","name":"Produto","category":"BOOKS","priceInCents":100,"currency":"BRL","initialStock":1}""" +
            " ".repeat(70_000)
        mockMvc.perform(
            post("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(hugePayload),
        )
            .andExpect(status().isContentTooLarge)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"))
    }

    @Test
    fun `deve expor especificacao OpenAPI e Swagger UI com contratos das interfaces e schema ProblemDetail enriquecido`() {
        val apiDocsResult = mockMvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.info.title").value("Kotlin Spring gRPC Template — Arquitetura Hexagonal"))
            .andExpect(
                jsonPath(
                    "$.tags[*].name",
                    containsInAnyOrder("Produtos (REST)", "Pedidos (REST -> gRPC Client)")
                )
            )
            .andExpect(jsonPath("$.paths['/api/v1/products'].post.responses['201']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/products'].post.responses['400']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/products'].post.responses['409']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/products'].get.responses['200']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/products'].get.responses['400']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/products'].get.parameters[?(@.name=='page')].schema.type").value("integer"))
            .andExpect(jsonPath("$.paths['/api/v1/products'].get.parameters[?(@.name=='size')].schema.type").value("integer"))
            .andExpect(jsonPath("$.paths['/api/v1/products/{id}'].get.responses['200']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/products/{id}'].get.responses['400']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/products/{id}'].get.responses['404']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/orders'].post.responses['201']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/orders'].post.responses['400']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/orders'].post.responses['404']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/orders'].post.responses['422']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/orders'].post.responses['503']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/orders/{id}'].get.responses['200']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/orders/{id}'].get.responses['400']").exists())
            .andExpect(jsonPath("$.paths['/api/v1/orders/{id}'].get.responses['404']").exists())
            .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.errorCode").exists())
            .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.category").exists())
            .andExpect(
                jsonPath(
                    "$.components.schemas.ProblemDetail.properties.category.enum",
                    containsInAnyOrder(*ErrorCategory.entries.map { it.name }.toTypedArray()),
                ),
            )
            .andExpect(
                jsonPath(
                    "$.components.schemas.ProblemDetail.properties.category.enum",
                    hasSize<String>(ErrorCategory.entries.size),
                ),
            )
            .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.timestamp").exists())
            .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.fields").exists())
            .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.properties").doesNotExist())
            .andExpect(jsonPath("$.components.schemas.CreateProductWebRequest.properties.sku.description").exists())
            .andExpect(jsonPath("$.components.schemas.PlaceOrderWebRequest.properties.productId.description").exists())
            .andExpect(
                jsonPath("$.components.schemas.PageResultProductWebResponse.properties.items.items['\$ref']")
                    .value("#/components/schemas/ProductWebResponse"),
            )
            .andReturn()

        val apiDocsJson = apiDocsResult.response.contentAsString
        assertTrue(apiDocsJson.contains("PageResultProductWebResponse"))

        mockMvc.perform(get("/swagger-ui/index.html"))
            .andExpect(status().isOk)
    }

    @Test
    fun `deve carregar configuracao do circuit breaker product-catalog sem thread pool e ignorando erros de negocio`() {
        assertTrue(resilience4JProperties.isDisableThreadPool)
        assertTrue(resilience4JProperties.isDisableTimeLimiter)

        val breaker = circuitBreakerRegistry.circuitBreaker("product-catalog")
        val config = breaker.circuitBreakerConfig

        assertEquals(10, config.slidingWindowSize)
        assertEquals(5, config.minimumNumberOfCalls)
        assertEquals(50.0f, config.failureRateThreshold)
        assertTrue(
            config.recordExceptionPredicate.test(
                CatalogServiceUnavailableException("Catálogo indisponível."),
            ),
        )
        assertTrue(
            config.ignoreExceptionPredicate.test(
                OrderInsufficientStockException(UUID.randomUUID(), "Estoque insuficiente."),
            ),
        )
        assertTrue(
            config.ignoreExceptionPredicate.test(
                OrderCatalogProductNotFoundException(UUID.randomUUID(), "Produto não encontrado."),
            ),
        )
        assertTrue(
            config.ignoreExceptionPredicate.test(
                IllegalArgumentException("Argumento inválido."),
            ),
        )
    }

    private companion object {
        private val ERROR_CODE_KEY: Metadata.Key<String> =
            Metadata.Key.of("error-code", Metadata.ASCII_STRING_MARSHALLER)
        private val ERROR_CATEGORY_KEY: Metadata.Key<String> =
            Metadata.Key.of("error-category", Metadata.ASCII_STRING_MARSHALLER)
    }
}
