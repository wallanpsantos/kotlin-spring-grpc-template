package com.example.kotlin_spring_grpc_template.order.driven.grpc

import com.example.contracts.product.v1.ProductCatalogServiceGrpc
import com.example.contracts.product.v1.ProductCategoryProto
import com.example.contracts.product.v1.ProductGrpcResponse
import com.example.contracts.product.v1.ReserveStockGrpcRequest
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.CatalogServiceUnavailableException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderCatalogProductNotFoundException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderInsufficientStockException
import com.example.kotlin_spring_grpc_template.order.driven.grpc.adapters.ProductCatalogGrpcAdapter
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.github.resilience4j.timelimiter.TimeLimiterRegistry
import io.grpc.Context
import io.grpc.ManagedChannel
import io.grpc.Server
import io.grpc.Status
import io.grpc.StatusRuntimeException
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.stub.StreamObserver
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigurationProperties
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Testes isolados da fronteira de saída gRPC (`ProductCatalogGrpcAdapter`) usando servidor `in-process`
 * (equivalente ao WireMock para gRPC), sem contexto Spring nem Docker.
 */
class ProductCatalogGrpcAdapterTest {

    private lateinit var fakeServer: FakeProductCatalogGrpcServer
    private lateinit var server: Server
    private lateinit var channel: ManagedChannel

    @BeforeEach
    fun setUp() {
        val serverName = InProcessServerBuilder.generateName()
        fakeServer = FakeProductCatalogGrpcServer()
        server = InProcessServerBuilder.forName(serverName)
            .addService(fakeServer)
            .build()
            .start()
        channel = InProcessChannelBuilder.forName(serverName)
            .directExecutor()
            .build()
    }

    @AfterEach
    fun tearDown() {
        channel.shutdownNow()
        server.shutdownNow()
        channel.awaitTermination(5, TimeUnit.SECONDS)
        server.awaitTermination(5, TimeUnit.SECONDS)
    }

    @Test
    fun `deve reservar estoque e mapear resposta Protobuf para CatalogProductSnapshot`() {
        val productId = UUID.randomUUID()
        var deadlineWasPresent = false
        fakeServer.handler = { request, responseObserver ->
            deadlineWasPresent = Context.current().deadline != null
            responseObserver.onNext(
                ProductGrpcResponse.newBuilder()
                    .setId(request.productId)
                    .setSku("NB-DEV-01")
                    .setName("Notebook Dev")
                    .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                    .setPriceInCents(450_000L)
                    .setCurrency("BRL")
                    .setStockQuantity(7)
                    .setCreatedAt("2026-12-13T10:00:00Z")
                    .build(),
            )
            responseObserver.onCompleted()
        }
        val adapter = createAdapter(deadlineMs = 2_000L)

        val snapshot = adapter.reserveStock(productId, 3)

        assertTrue(deadlineWasPresent, "Toda chamada do cliente gRPC deve propagar deadline ao servidor.")
        assertEquals(productId.toString(), fakeServer.lastRequest?.productId)
        assertEquals(3, fakeServer.lastRequest?.quantity)
        assertEquals(productId, snapshot.productId)
        assertEquals("NB-DEV-01", snapshot.sku)
        assertEquals("Notebook Dev", snapshot.name)
        assertEquals(450_000L, snapshot.unitPrice.amountInCents)
        assertEquals("BRL", snapshot.unitPrice.currency)
    }

    @Test
    fun `deve traduzir Status NOT_FOUND para OrderCatalogProductNotFoundException`() {
        val productId = UUID.randomUUID()
        val detail = "Produto '$productId' não foi encontrado no catálogo."
        fakeServer.handler = { _, responseObserver ->
            responseObserver.onError(Status.NOT_FOUND.withDescription(detail).asRuntimeException())
        }
        val adapter = createAdapter()

        val exception = assertThrows<OrderCatalogProductNotFoundException> {
            adapter.reserveStock(productId, 1)
        }

        assertEquals("CATALOG_PRODUCT_NOT_FOUND", exception.code)
        assertEquals(detail, exception.message)
    }

    @Test
    fun `deve traduzir Status FAILED_PRECONDITION para OrderInsufficientStockException`() {
        val productId = UUID.randomUUID()
        val detail = "Estoque insuficiente: solicitado=10, disponível=2."
        fakeServer.handler = { _, responseObserver ->
            responseObserver.onError(Status.FAILED_PRECONDITION.withDescription(detail).asRuntimeException())
        }
        val adapter = createAdapter()

        val exception = assertThrows<OrderInsufficientStockException> {
            adapter.reserveStock(productId, 10)
        }

        assertEquals("ORDER_INSUFFICIENT_STOCK", exception.code)
        assertEquals(detail, exception.message)
    }

    @Test
    fun `deve traduzir Status INVALID_ARGUMENT para IllegalArgumentException`() {
        val productId = UUID.randomUUID()
        val detail = "Quantidade informada é inválida."
        fakeServer.handler = { _, responseObserver ->
            responseObserver.onError(Status.INVALID_ARGUMENT.withDescription(detail).asRuntimeException())
        }
        val adapter = createAdapter()

        val exception = assertThrows<IllegalArgumentException> {
            adapter.reserveStock(productId, 1)
        }

        assertEquals(detail, exception.message)
        assertIs<StatusRuntimeException>(exception.cause)
    }

    @Test
    fun `deve rejeitar deadlineMs fora do intervalo permitido`() {
        assertThrows<IllegalArgumentException> { createAdapter(deadlineMs = 0L) }
        assertThrows<IllegalArgumentException> { createAdapter(deadlineMs = -10L) }
        assertThrows<IllegalArgumentException> { createAdapter(deadlineMs = 30_001L) }
    }

    @Test
    fun `deve usar fallback pt-BR para descricao nula ou vazia e sanitizar descricoes remotas longas ou com CRLF`() {
        val productId = UUID.randomUUID()
        val adapter = createAdapter()

        fakeServer.handler = { _, observer ->
            observer.onError(Status.NOT_FOUND.asRuntimeException())
        }
        val notFoundNull = assertThrows<OrderCatalogProductNotFoundException> { adapter.reserveStock(productId, 1) }
        assertTrue(notFoundNull.message.contains(productId.toString()))

        fakeServer.handler = { _, observer ->
            observer.onError(Status.FAILED_PRECONDITION.withDescription("   ").asRuntimeException())
        }
        val stockBlank = assertThrows<OrderInsufficientStockException> { adapter.reserveStock(productId, 1) }
        assertTrue(stockBlank.message.contains(productId.toString()))

        fakeServer.handler = { _, observer ->
            observer.onError(Status.INVALID_ARGUMENT.asRuntimeException())
        }
        val invalidNull = assertThrows<IllegalArgumentException> { adapter.reserveStock(productId, 1) }
        assertEquals("Dados inválidos enviados ao catálogo via gRPC.", invalidNull.message)

        val longRemoteDetail = "Falha\r\nforjada " + "Z".repeat(300)
        fakeServer.handler = { _, observer ->
            observer.onError(Status.FAILED_PRECONDITION.withDescription(longRemoteDetail).asRuntimeException())
        }
        val sanitized = assertThrows<OrderInsufficientStockException> { adapter.reserveStock(productId, 1) }
        assertFalse(sanitized.message.contains("\r"))
        assertFalse(sanitized.message.contains("\n"))
        assertTrue(sanitized.message.endsWith("..."))
        assertTrue(sanitized.message.length <= 203)
    }

    @Test
    fun `deve traduzir resposta upstream malformada, divergente ou com overflow para CatalogServiceUnavailableException`() {
        val productId = UUID.randomUUID()
        val adapter = createAdapter()
        val invalidResponses = listOf(
            ProductGrpcResponse.getDefaultInstance(),
            validResponse(productId).setId("nao-uuid").build(),
            validResponse(productId).setId(UUID.randomUUID().toString()).build(),
            validResponse(productId).setSku("").build(),
            validResponse(productId).setName("N".repeat(161)).build(),
            validResponse(productId).setPriceInCents(-10L).build(),
            validResponse(productId).setCurrency("123").build(),
            validResponse(productId).setPriceInCents(Long.MAX_VALUE).build(),
        )

        invalidResponses.forEach { badResponse ->
            fakeServer.handler = { _, responseObserver ->
                responseObserver.onNext(badResponse)
                responseObserver.onCompleted()
            }

            val exception = assertThrows<CatalogServiceUnavailableException> {
                adapter.reserveStock(productId, 2)
            }
            assertEquals("CATALOG_SERVICE_UNAVAILABLE", exception.code)
        }
    }

    @Test
    fun `deve interromper chamada por deadline e traduzir DEADLINE_EXCEEDED para CatalogServiceUnavailableException`() {
        val productId = UUID.randomUUID()
        fakeServer.handler = { _, _ ->
            // Aguarda até o deadline cancelar o contexto gRPC para não segurar a execução após o timeout.
            val cancelled = CountDownLatch(1)
            Context.current().addListener({ cancelled.countDown() }, Runnable::run)
            cancelled.await(2, TimeUnit.SECONDS)
        }
        val adapter = createAdapter(deadlineMs = 150L)

        val exception = assertThrows<CatalogServiceUnavailableException> {
            adapter.reserveStock(productId, 1)
        }

        assertEquals("CATALOG_SERVICE_UNAVAILABLE", exception.code)
        assertTrue(exception.message.contains("150ms"))
        val cause = assertIs<StatusRuntimeException>(exception.cause)
        assertEquals(Status.Code.DEADLINE_EXCEEDED, cause.status.code)
    }

    @Test
    fun `deve traduzir Status UNAVAILABLE para CatalogServiceUnavailableException`() {
        val productId = UUID.randomUUID()
        fakeServer.handler = { _, responseObserver ->
            responseObserver.onError(Status.UNAVAILABLE.withDescription("Canal indisponível.").asRuntimeException())
        }
        val adapter = createAdapter()

        val exception = assertThrows<CatalogServiceUnavailableException> {
            adapter.reserveStock(productId, 1)
        }

        assertEquals("CATALOG_SERVICE_UNAVAILABLE", exception.code)
        assertTrue(exception.message.contains("UNAVAILABLE"))
        assertIs<StatusRuntimeException>(exception.cause)
    }

    @Test
    fun `deve traduzir Status ABORTED e INTERNAL para CatalogServiceUnavailableException`() {
        val productId = UUID.randomUUID()
        val adapter = createAdapter()

        fakeServer.handler = { _, responseObserver ->
            responseObserver.onError(Status.ABORTED.withDescription("Conflito.").asRuntimeException())
        }
        val abortedEx = assertThrows<CatalogServiceUnavailableException> {
            adapter.reserveStock(productId, 1)
        }
        assertTrue(abortedEx.message.contains("ABORTED"))
        assertIs<StatusRuntimeException>(abortedEx.cause)

        fakeServer.handler = { _, responseObserver ->
            responseObserver.onError(Status.INTERNAL.withDescription("Erro interno.").asRuntimeException())
        }
        val internalEx = assertThrows<CatalogServiceUnavailableException> {
            adapter.reserveStock(productId, 1)
        }
        assertTrue(internalEx.message.contains("INTERNAL"))
        assertIs<StatusRuntimeException>(internalEx.cause)
    }

    @Test
    fun `deve abrir circuit breaker apos falhas de infraestrutura e falhar rapido sem acionar servidor gRPC`() {
        val productId = UUID.randomUUID()
        fakeServer.handler = { _, responseObserver ->
            responseObserver.onError(Status.UNAVAILABLE.withDescription("Canal indisponível.").asRuntimeException())
        }
        val adapter = createAdapter(
            circuitBreaker = createResilience4jCircuitBreaker(minimumCalls = 3, slidingWindowSize = 4),
        )

        repeat(3) {
            val failure = assertThrows<CatalogServiceUnavailableException> {
                adapter.reserveStock(productId, 1)
            }
            assertEquals("CATALOG_SERVICE_UNAVAILABLE", failure.code)
        }
        assertEquals(3, fakeServer.callCount.get())

        val shortCircuited = assertThrows<CatalogServiceUnavailableException> {
            adapter.reserveStock(productId, 1)
        }

        assertEquals("CATALOG_SERVICE_UNAVAILABLE", shortCircuited.code)
        assertTrue(shortCircuited.message.contains("circuito aberto"))
        assertIs<CallNotPermittedException>(shortCircuited.cause)
        assertEquals(3, fakeServer.callCount.get())
    }

    @Test
    fun `nao deve abrir circuit breaker para erros de negocio ou validacao retornados pelo catalogo`() {
        val productId = UUID.randomUUID()
        val adapter = createAdapter(
            circuitBreaker = createResilience4jCircuitBreaker(minimumCalls = 3, slidingWindowSize = 4),
        )

        fakeServer.handler = { _, observer ->
            observer.onError(Status.NOT_FOUND.withDescription("Produto não encontrado.").asRuntimeException())
        }
        repeat(2) {
            assertThrows<OrderCatalogProductNotFoundException> { adapter.reserveStock(productId, 1) }
        }

        fakeServer.handler = { _, observer ->
            observer.onError(Status.FAILED_PRECONDITION.withDescription("Estoque insuficiente.").asRuntimeException())
        }
        repeat(2) {
            assertThrows<OrderInsufficientStockException> { adapter.reserveStock(productId, 5) }
        }

        fakeServer.handler = { _, observer ->
            observer.onError(Status.INVALID_ARGUMENT.withDescription("Quantidade inválida.").asRuntimeException())
        }
        repeat(2) {
            assertThrows<IllegalArgumentException> { adapter.reserveStock(productId, 1) }
        }
        assertEquals(6, fakeServer.callCount.get())

        fakeServer.handler = { _, observer ->
            observer.onNext(validResponse(productId).build())
            observer.onCompleted()
        }
        val snapshot = adapter.reserveStock(productId, 1)

        assertEquals(productId, snapshot.productId)
        assertEquals(7, fakeServer.callCount.get())
    }

    private fun validResponse(productId: UUID): ProductGrpcResponse.Builder =
        ProductGrpcResponse.newBuilder()
            .setId(productId.toString())
            .setSku("VALID-01")
            .setName("Produto Válido")
            .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
            .setPriceInCents(10_000L)
            .setCurrency("BRL")
            .setStockQuantity(5)
            .setCreatedAt("2026-12-13T10:00:00Z")

    private fun createAdapter(
        deadlineMs: Long = 2_000L,
        circuitBreaker: CircuitBreaker? = null,
    ): ProductCatalogGrpcAdapter =
        ProductCatalogGrpcAdapter(
            blockingStub = ProductCatalogServiceGrpc.newBlockingStub(channel),
            deadlineMs = deadlineMs,
            circuitBreaker = circuitBreaker,
        )

    private fun createResilience4jCircuitBreaker(
        minimumCalls: Int = 3,
        slidingWindowSize: Int = 4,
    ): CircuitBreaker {
        val config = CircuitBreakerConfig.custom()
            .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
            .slidingWindowSize(slidingWindowSize)
            .minimumNumberOfCalls(minimumCalls)
            .failureRateThreshold(50.0f)
            .recordExceptions(CatalogServiceUnavailableException::class.java)
            .ignoreExceptions(
                OrderCatalogProductNotFoundException::class.java,
                OrderInsufficientStockException::class.java,
                IllegalArgumentException::class.java,
            )
            .build()
        val properties = Resilience4JConfigurationProperties().apply {
            isDisableThreadPool = true
            isDisableTimeLimiter = true
        }
        val factory = Resilience4JCircuitBreakerFactory(
            CircuitBreakerRegistry.of(config),
            TimeLimiterRegistry.ofDefaults(),
            null,
            properties,
        )
        return factory.create("product-catalog")
    }

    private class FakeProductCatalogGrpcServer : ProductCatalogServiceGrpc.ProductCatalogServiceImplBase() {
        val callCount = AtomicInteger(0)

        @Volatile
        var lastRequest: ReserveStockGrpcRequest? = null

        @Volatile
        var handler: (ReserveStockGrpcRequest, StreamObserver<ProductGrpcResponse>) -> Unit = { _, observer ->
            observer.onError(Status.UNIMPLEMENTED.asRuntimeException())
        }

        override fun reserveStock(
            request: ReserveStockGrpcRequest,
            responseObserver: StreamObserver<ProductGrpcResponse>,
        ) {
            callCount.incrementAndGet()
            lastRequest = request
            handler(request, responseObserver)
        }
    }
}
