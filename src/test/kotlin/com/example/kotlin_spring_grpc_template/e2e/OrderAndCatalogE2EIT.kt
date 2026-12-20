package com.example.kotlin_spring_grpc_template.e2e

import com.example.contracts.product.v1.GetProductGrpcRequest
import com.example.contracts.product.v1.ProductCatalogServiceGrpc
import com.example.contracts.product.v1.ProductCategoryProto
import com.example.contracts.product.v1.StreamProductsGrpcRequest
import com.example.kotlin_spring_grpc_template.TestcontainersConfiguration
import io.grpc.ManagedChannel
import io.grpc.ManagedChannelBuilder
import io.grpc.Metadata
import io.grpc.Status
import io.grpc.StatusRuntimeException
import io.grpc.health.v1.HealthCheckRequest
import io.grpc.health.v1.HealthCheckResponse
import io.grpc.health.v1.HealthGrpc
import io.grpc.reflection.v1.ServerReflectionGrpc
import io.grpc.reflection.v1.ServerReflectionRequest
import io.grpc.reflection.v1.ServerReflectionResponse
import io.grpc.stub.StreamObserver
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import tools.jackson.databind.ObjectMapper
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Teste End-to-End (topo da pirâmide) exercitando Tomcat HTTP real e servidor gRPC Netty/HTTP/2 real
 * sobre TCP localhost (sem `@AutoConfigureTestGrpcTransport`), conectados ao PostgreSQL 18.4 via Testcontainers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration::class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OrderAndCatalogE2EIT {

    @LocalServerPort
    private var httpPort: Int = 0

    @LocalGrpcServerPort
    private var grpcPort: Int = 0

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    private lateinit var httpClient: HttpClient
    private lateinit var realGrpcChannel: ManagedChannel

    @BeforeAll
    fun setUpTransportClients() {
        httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build()
        realGrpcChannel = ManagedChannelBuilder.forAddress("localhost", grpcPort)
            .usePlaintext()
            .build()
    }

    @BeforeEach
    fun cleanDatabase() {
        jdbcTemplate.execute("TRUNCATE TABLE orders, products")
    }

    @AfterAll
    fun tearDown() {
        try {
            if (::realGrpcChannel.isInitialized) {
                realGrpcChannel.shutdownNow()
                realGrpcChannel.awaitTermination(5, TimeUnit.SECONDS)
            }
        } finally {
            jdbcTemplate.execute("TRUNCATE TABLE orders, products")
            if (::httpClient.isInitialized) {
                httpClient.close()
            }
        }
    }

    @Test
    fun `deve executar jornada ponta a ponta sobre HTTP e gRPC TCP HTTP2 reais com PostgreSQL 18`() {
        assertTrue(grpcPort > 0, "Porta gRPC real deve estar ativa.")
        assertEquals(allocatedGrpcPort, grpcPort)

        val createProductPayload = """
            {
              "sku": "E2E-TCP-01",
              "name": "Notebook E2E HTTP/2",
              "category": "ELECTRONICS",
              "priceInCents": 15000,
              "currency": "BRL",
              "initialStock": 10
            }
        """.trimIndent()
        val createProductRes = postJson("/api/v1/products", createProductPayload)
        assertEquals(201, createProductRes.statusCode())
        val productId = objectMapper.readTree(createProductRes.body()).get("id").asString()

        val getProductRes = get("/api/v1/products/$productId")
        assertEquals(200, getProductRes.statusCode())
        assertEquals("E2E-TCP-01", objectMapper.readTree(getProductRes.body()).get("sku").asString())

        val placeOrderRes = postJson("/api/v1/orders", """{"productId":"$productId","quantity":3}""")
        assertEquals(201, placeOrderRes.statusCode())
        val orderJson = objectMapper.readTree(placeOrderRes.body())
        val orderId = orderJson.get("id").asString()
        assertEquals(45_000L, orderJson.get("totalPriceInCents").asLong())
        assertEquals("CONFIRMED", orderJson.get("status").asString())

        val getOrderRes = get("/api/v1/orders/$orderId")
        assertEquals(200, getOrderRes.statusCode())
        assertEquals("nosniff", getOrderRes.headers().firstValue("X-Content-Type-Options").orElse(null))
        assertEquals("DENY", getOrderRes.headers().firstValue("X-Frame-Options").orElse(null))
        assertEquals("no-store", getOrderRes.headers().firstValue("Cache-Control").orElse(null))
        val fetchedOrderJson = objectMapper.readTree(getOrderRes.body())
        assertEquals(productId, fetchedOrderJson.get("productId").asString())
        assertEquals(45_000L, fetchedOrderJson.get("totalPriceInCents").asLong())

        val realStub = ProductCatalogServiceGrpc.newBlockingStub(realGrpcChannel)
        val grpcProduct = realStub
            .withDeadlineAfter(5, TimeUnit.SECONDS)
            .getProduct(GetProductGrpcRequest.newBuilder().setProductId(productId).build())
        assertEquals(7, grpcProduct.stockQuantity)

        val streamed = realStub
            .withDeadlineAfter(5, TimeUnit.SECONDS)
            .streamProducts(
                StreamProductsGrpcRequest.newBuilder()
                    .setCategoryFilter(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                    .setMaxResults(10)
                    .build(),
            ).asSequence().toList()
        assertTrue(streamed.any { it.id == productId && it.stockQuantity == 7 })

        val insufficientOrderRes = postJson("/api/v1/orders", """{"productId":"$productId","quantity":50}""")
        assertEquals(422, insufficientOrderRes.statusCode())
        assertEquals(
            "ORDER_INSUFFICIENT_STOCK",
            objectMapper.readTree(insufficientOrderRes.body()).get("errorCode").asString(),
        )

        val notFoundOrderRes = postJson("/api/v1/orders", """{"productId":"${UUID.randomUUID()}","quantity":1}""")
        assertEquals(404, notFoundOrderRes.statusCode())
        assertEquals(
            "CATALOG_PRODUCT_NOT_FOUND",
            objectMapper.readTree(notFoundOrderRes.body()).get("errorCode").asString(),
        )

        val realGrpcNotFoundEx = assertThrows<StatusRuntimeException> {
            realStub
                .withDeadlineAfter(5, TimeUnit.SECONDS)
                .getProduct(GetProductGrpcRequest.newBuilder().setProductId(UUID.randomUUID().toString()).build())
        }
        assertEquals(Status.Code.NOT_FOUND, realGrpcNotFoundEx.status.code)
        assertEquals("PRODUCT_NOT_FOUND", realGrpcNotFoundEx.trailers?.get(ERROR_CODE_KEY))
        assertEquals("NOT_FOUND", realGrpcNotFoundEx.trailers?.get(ERROR_CATEGORY_KEY))
    }

    @Test
    fun `deve expor gRPC Health SERVING, Server Reflection com ProductCatalogService e Actuator HTTP UP sobre rede real`() {
        val healthResponse = HealthGrpc.newBlockingStub(realGrpcChannel)
            .withDeadlineAfter(5, TimeUnit.SECONDS)
            .check(HealthCheckRequest.getDefaultInstance())
        assertEquals(HealthCheckResponse.ServingStatus.SERVING, healthResponse.status)

        val services = CopyOnWriteArrayList<String>()
        val latch = CountDownLatch(1)
        val streamError = AtomicReference<Throwable?>(null)
        val requestObserver = ServerReflectionGrpc.newStub(realGrpcChannel)
            .withDeadlineAfter(5, TimeUnit.SECONDS)
            .serverReflectionInfo(
                object : StreamObserver<ServerReflectionResponse> {
                    override fun onNext(value: ServerReflectionResponse) {
                        if (value.hasListServicesResponse()) {
                            value.listServicesResponse.serviceList.forEach { services.add(it.name) }
                        }
                    }

                    override fun onError(t: Throwable) {
                        streamError.set(t)
                        latch.countDown()
                    }

                    override fun onCompleted() {
                        latch.countDown()
                    }
                },
            )
        requestObserver.onNext(ServerReflectionRequest.newBuilder().setListServices("").build())
        requestObserver.onCompleted()

        assertTrue(latch.await(5, TimeUnit.SECONDS), "Timeout aguardando resposta do gRPC Server Reflection.")
        assertNull(streamError.get(), "Erro inesperado ao consultar Server Reflection: ${streamError.get()}")
        assertTrue(
            services.contains("product.v1.ProductCatalogService"),
            "Serviços expostos pelo Server Reflection: $services",
        )

        val actuatorRes = get("/actuator/health")
        assertEquals(200, actuatorRes.statusCode())
        assertEquals("UP", objectMapper.readTree(actuatorRes.body()).get("status").asString())
    }

    private fun postJson(path: String, payload: String): HttpResponse<String> {
        val request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:$httpPort$path"))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun get(path: String): HttpResponse<String> {
        val request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:$httpPort$path"))
            .timeout(Duration.ofSeconds(10))
            .GET()
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    companion object {
        private val ERROR_CODE_KEY: Metadata.Key<String> =
            Metadata.Key.of("error-code", Metadata.ASCII_STRING_MARSHALLER)
        private val ERROR_CATEGORY_KEY: Metadata.Key<String> =
            Metadata.Key.of("error-category", Metadata.ASCII_STRING_MARSHALLER)
        private val allocatedGrpcPort: Int = ServerSocket(0).use { it.localPort }

        @JvmStatic
        @DynamicPropertySource
        fun registerRealNetworkProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.grpc.server.port") { allocatedGrpcPort }
            registry.add("spring.grpc.server.reflection.enabled") { true }
            registry.add("spring.grpc.client.channel.product-catalog.target") {
                "static://localhost:$allocatedGrpcPort"
            }
        }
    }
}
