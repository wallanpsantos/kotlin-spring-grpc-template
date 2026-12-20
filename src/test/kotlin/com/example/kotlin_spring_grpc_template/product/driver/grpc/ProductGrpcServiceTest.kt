package com.example.kotlin_spring_grpc_template.product.driver.grpc

import com.example.contracts.product.v1.CreateProductGrpcRequest
import com.example.contracts.product.v1.GetProductGrpcRequest
import com.example.contracts.product.v1.ProductCatalogServiceGrpc
import com.example.contracts.product.v1.ProductCategoryProto
import com.example.contracts.product.v1.ProductGrpcResponse
import com.example.contracts.product.v1.ReserveStockGrpcRequest
import com.example.contracts.product.v1.StreamProductsGrpcRequest
import com.example.kotlin_spring_grpc_template.config.grpc.GlobalGrpcExceptionHandler
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.CreateProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.GetProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.ReserveStockInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.StreamProductsInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.CreateProductCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.ReserveStockCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.GetProductQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.StreamProductsQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.DuplicateSkuException
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.InsufficientStockException
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.ProductNotFoundException
import com.example.kotlin_spring_grpc_template.product.driver.grpc.services.ProductGrpcService
import io.grpc.Context
import io.grpc.ForwardingServerCallListener
import io.grpc.ManagedChannel
import io.grpc.Metadata
import io.grpc.Server
import io.grpc.ServerCall
import io.grpc.ServerCallHandler
import io.grpc.ServerInterceptor
import io.grpc.ServerInterceptors
import io.grpc.Status
import io.grpc.StatusRuntimeException
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.stub.StreamObserver
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.dao.OptimisticLockingFailureException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Testes isolados do servidor gRPC (`ProductGrpcService`) + `GlobalGrpcExceptionHandler` usando
 * `InProcessServerBuilder`, validando contratos Protobuf, validações de borda e trailers `Metadata` sem Spring/DB.
 */
class ProductGrpcServiceTest {

    private lateinit var server: Server
    private lateinit var channel: ManagedChannel
    private lateinit var stub: ProductCatalogServiceGrpc.ProductCatalogServiceBlockingStub

    private var createHandler: (CreateProductCommand) -> ProductResult = { command ->
        sampleProductResult(
            sku = command.sku,
            name = command.name,
            category = command.category,
            currency = command.currency
        )
    }
    private var getHandler: (GetProductQuery) -> ProductResult = { query ->
        sampleProductResult(id = query.productId)
    }
    private var streamHandler: (StreamProductsQuery) -> List<ProductResult> = { emptyList() }
    private var reserveHandler: (ReserveStockCommand) -> ProductResult = { command ->
        sampleProductResult(id = command.productId, stockQuantity = 10 - command.quantity)
    }

    @BeforeEach
    fun setUp() {
        val service = ProductGrpcService(
            createProductInputPort = CreateProductInputPort { command -> createHandler(command) },
            getProductInputPort = GetProductInputPort { query -> getHandler(query) },
            streamProductsInputPort = StreamProductsInputPort { query -> streamHandler(query) },
            reserveStockInputPort = ReserveStockInputPort { command -> reserveHandler(command) },
        )
        val interceptedService = ServerInterceptors.intercept(
            service,
            GlobalExceptionHandlerServerInterceptor(GlobalGrpcExceptionHandler()),
        )

        val serverName = InProcessServerBuilder.generateName()
        server = InProcessServerBuilder.forName(serverName)
            .addService(interceptedService)
            .build()
            .start()
        channel = InProcessChannelBuilder.forName(serverName)
            .directExecutor()
            .build()
        stub = ProductCatalogServiceGrpc.newBlockingStub(channel)
    }

    @AfterEach
    fun tearDown() {
        channel.shutdownNow()
        server.shutdownNow()
        channel.awaitTermination(5, TimeUnit.SECONDS)
        server.awaitTermination(5, TimeUnit.SECONDS)
    }

    @Test
    fun `deve criar produto via Unary RPC aplicando moeda padrao BRL quando omitida`() {
        var capturedCommand: CreateProductCommand? = null
        createHandler = { command ->
            capturedCommand = command
            sampleProductResult(
                sku = command.sku,
                name = command.name,
                category = command.category,
                priceInCents = command.priceInCents,
                currency = command.currency,
                stockQuantity = command.initialStock,
            )
        }

        val response = stub.createProduct(
            CreateProductGrpcRequest.newBuilder()
                .setSku("GRPC-BRL-01")
                .setName("Livro gRPC Kotlin")
                .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_BOOKS)
                .setPriceInCents(12_900L)
                .setInitialStock(8)
                .build(),
        )

        assertEquals("BRL", capturedCommand?.currency)
        assertEquals("BOOKS", capturedCommand?.category)
        assertEquals("GRPC-BRL-01", response.sku)
        assertEquals("BRL", response.currency)
        assertEquals(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_BOOKS, response.category)
    }

    @Test
    fun `deve consultar produto por UUID via Unary RPC mapeando todas as categorias e createdAt`() {
        val productId = UUID.randomUUID()
        getHandler = { query ->
            sampleProductResult(
                id = query.productId,
                sku = "HOME-01",
                category = "HOME",
            )
        }
        val homeResponse = stub.getProduct(GetProductGrpcRequest.newBuilder().setProductId(productId.toString()).build())
        assertEquals(productId.toString(), homeResponse.id)
        assertEquals(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_HOME, homeResponse.category)
        assertEquals("2026-12-13T10:00:00Z", homeResponse.createdAt)

        getHandler = { query -> sampleProductResult(id = query.productId, sku = "OTH-01", category = "OTHER") }
        val otherResponse = stub.getProduct(GetProductGrpcRequest.newBuilder().setProductId(productId.toString()).build())
        assertEquals(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_OTHER, otherResponse.category)
    }

    @Test
    fun `deve rejeitar CreateProduct com categoria UNSPECIFIED, UNRECOGNIZED ou campos acima do limite`() {
        val unspecifiedEx = assertThrows<StatusRuntimeException> {
            stub.createProduct(
                CreateProductGrpcRequest.newBuilder()
                    .setSku("GRPC-UNSPEC-01")
                    .setName("Produto")
                    .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_UNSPECIFIED)
                    .setPriceInCents(1_000L)
                    .setInitialStock(1)
                    .build(),
            )
        }
        assertEquals(Status.Code.INVALID_ARGUMENT, unspecifiedEx.status.code)

        val unrecognizedEx = assertThrows<StatusRuntimeException> {
            stub.createProduct(
                CreateProductGrpcRequest.newBuilder()
                    .setSku("GRPC-UNREC-01")
                    .setName("Produto")
                    .setCategoryValue(999)
                    .setPriceInCents(1_000L)
                    .setInitialStock(1)
                    .build(),
            )
        }
        assertEquals(Status.Code.INVALID_ARGUMENT, unrecognizedEx.status.code)

        val hugeSkuEx = assertThrows<StatusRuntimeException> {
            stub.createProduct(
                CreateProductGrpcRequest.newBuilder()
                    .setSku("S".repeat(129))
                    .setName("Produto")
                    .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_BOOKS)
                    .setPriceInCents(1_000L)
                    .setInitialStock(1)
                    .build(),
            )
        }
        assertEquals(Status.Code.INVALID_ARGUMENT, hugeSkuEx.status.code)
    }

    @Test
    fun `deve falhar com INTERNAL sem fallback silencioso quando categoria interna nao possuir mapeamento Protobuf`() {
        createHandler = { sampleProductResult(category = "UNMAPPED") }

        val exception = assertThrows<StatusRuntimeException> {
            stub.createProduct(
                CreateProductGrpcRequest.newBuilder()
                    .setSku("UNMAP-01")
                    .setName("Produto")
                    .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_OTHER)
                    .setPriceInCents(1_000L)
                    .setInitialStock(1)
                    .build(),
            )
        }

        assertEquals(Status.Code.INTERNAL, exception.status.code)
        assertFalse(exception.status.description.orEmpty().contains("UNMAPPED"))
    }

    @Test
    fun `deve rejeitar GetProduct e ReserveStock com productId invalido, vazio ou payload longo com CRLF`() {
        val blankEx = assertThrows<StatusRuntimeException> {
            stub.getProduct(GetProductGrpcRequest.newBuilder().setProductId("  ").build())
        }
        assertEquals(Status.Code.INVALID_ARGUMENT, blankEx.status.code)

        val malformedEx = assertThrows<StatusRuntimeException> {
            stub.getProduct(GetProductGrpcRequest.newBuilder().setProductId("nao-eh-uuid").build())
        }
        assertEquals(Status.Code.INVALID_ARGUMENT, malformedEx.status.code)

        val hugeAndForgedId = "A\n".repeat(5_000)
        val oversizedEx = assertThrows<StatusRuntimeException> {
            stub.getProduct(GetProductGrpcRequest.newBuilder().setProductId(hugeAndForgedId).build())
        }
        assertEquals(Status.Code.INVALID_ARGUMENT, oversizedEx.status.code)
        assertFalse(oversizedEx.status.description.orEmpty().contains("\n"))
        assertTrue(oversizedEx.status.description.orEmpty().length <= 515)

        val reserveBlankEx = assertThrows<StatusRuntimeException> {
            stub.reserveStock(ReserveStockGrpcRequest.newBuilder().setProductId(" ").setQuantity(1).build())
        }
        assertEquals(Status.Code.INVALID_ARGUMENT, reserveBlankEx.status.code)

        val reserveInvalidEx = assertThrows<StatusRuntimeException> {
            stub.reserveStock(ReserveStockGrpcRequest.newBuilder().setProductId("uuid-invalido").setQuantity(1).build())
        }
        assertEquals(Status.Code.INVALID_ARGUMENT, reserveInvalidEx.status.code)
    }

    @Test
    fun `deve reservar estoque via Unary RPC delegando productId e quantity para a porta de entrada`() {
        val productId = UUID.randomUUID()
        var capturedCommand: ReserveStockCommand? = null
        reserveHandler = { command ->
            capturedCommand = command
            sampleProductResult(id = command.productId, stockQuantity = 17)
        }

        val response = stub.reserveStock(
            ReserveStockGrpcRequest.newBuilder()
                .setProductId(productId.toString())
                .setQuantity(3)
                .build(),
        )

        assertEquals(productId, capturedCommand?.productId)
        assertEquals(3, capturedCommand?.quantity)
        assertEquals(productId.toString(), response.id)
        assertEquals(17, response.stockQuantity)
    }

    @Test
    fun `deve transmitir produtos via Server-Streaming aplicando padrao 20 e teto 100 em maxResults`() {
        val capturedQueries = mutableListOf<StreamProductsQuery>()
        streamHandler = { query ->
            capturedQueries.add(query)
            listOf(
                sampleProductResult(sku = "STR-01", category = "ELECTRONICS"),
                sampleProductResult(sku = "STR-02", category = "ELECTRONICS"),
            )
        }

        val defaultLimitItems = stub.streamProducts(
            StreamProductsGrpcRequest.newBuilder()
                .setCategoryFilter(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_UNSPECIFIED)
                .setMaxResults(0)
                .build(),
        ).asSequence().toList()

        val negativeLimitItems = stub.streamProducts(
            StreamProductsGrpcRequest.newBuilder()
                .setCategoryFilter(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_UNSPECIFIED)
                .setMaxResults(-5)
                .build(),
        ).asSequence().toList()

        val cappedLimitItems = stub.streamProducts(
            StreamProductsGrpcRequest.newBuilder()
                .setCategoryFilter(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                .setMaxResults(500)
                .build(),
        ).asSequence().toList()

        assertEquals(2, defaultLimitItems.size)
        assertEquals(2, negativeLimitItems.size)
        assertEquals(2, cappedLimitItems.size)
        assertEquals(null, capturedQueries[0].category)
        assertEquals(20, capturedQueries[0].maxResults)
        assertEquals(null, capturedQueries[1].category)
        assertEquals(20, capturedQueries[1].maxResults)
        assertEquals("ELECTRONICS", capturedQueries[2].category)
        assertEquals(100, capturedQueries[2].maxResults)

        streamHandler = { emptyList() }
        val emptyItems = stub.streamProducts(StreamProductsGrpcRequest.getDefaultInstance()).asSequence().toList()
        assertEquals(0, emptyItems.size)
    }

    @Test
    fun `deve interromper StreamProducts silenciosamente quando Context estiver cancelado e preservar Status CANCELLED`() {
        var useCaseExecuted = false
        val service = ProductGrpcService(
            createProductInputPort = CreateProductInputPort { createHandler(it) },
            getProductInputPort = GetProductInputPort { getHandler(it) },
            streamProductsInputPort = StreamProductsInputPort {
                useCaseExecuted = true
                listOf(sampleProductResult())
            },
            reserveStockInputPort = ReserveStockInputPort { reserveHandler(it) },
        )
        var completedCalled = false
        var errorCalled = false
        val emitted = mutableListOf<ProductGrpcResponse>()
        val observer = object : StreamObserver<ProductGrpcResponse> {
            override fun onNext(value: ProductGrpcResponse) {
                emitted.add(value)
            }

            override fun onError(t: Throwable) {
                errorCalled = true
            }

            override fun onCompleted() {
                completedCalled = true
            }
        }

        val cancellable = Context.current().withCancellation()
        cancellable.cancel(null)
        cancellable.run {
            service.streamProducts(StreamProductsGrpcRequest.getDefaultInstance(), observer)
        }

        assertFalse(useCaseExecuted)
        assertTrue(emitted.isEmpty())
        assertFalse(completedCalled)
        assertFalse(errorCalled)

        streamHandler = { throw Status.CANCELLED.withDescription("cliente encerrou").asRuntimeException() }
        val cancelEx = assertThrows<StatusRuntimeException> {
            stub.streamProducts(StreamProductsGrpcRequest.getDefaultInstance()).asSequence().toList()
        }
        assertEquals(Status.Code.CANCELLED, cancelEx.status.code)
    }

    @Test
    fun `deve traduzir DomainException para Status gRPC e trailers Metadata error-code e error-category`() {
        val productId = UUID.randomUUID()

        getHandler = { throw ProductNotFoundException(productId) }
        val notFoundEx = assertThrows<StatusRuntimeException> {
            stub.getProduct(GetProductGrpcRequest.newBuilder().setProductId(productId.toString()).build())
        }
        assertEquals(Status.Code.NOT_FOUND, notFoundEx.status.code)
        assertEquals("PRODUCT_NOT_FOUND", notFoundEx.trailers?.get(ERROR_CODE_KEY))
        assertEquals("NOT_FOUND", notFoundEx.trailers?.get(ERROR_CATEGORY_KEY))

        createHandler = { throw DuplicateSkuException("DUP-01") }
        val conflictEx = assertThrows<StatusRuntimeException> {
            stub.createProduct(
                CreateProductGrpcRequest.newBuilder()
                    .setSku("DUP-01")
                    .setName("Produto")
                    .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_OTHER)
                    .setPriceInCents(1_000L)
                    .setInitialStock(1)
                    .build(),
            )
        }
        assertEquals(Status.Code.ALREADY_EXISTS, conflictEx.status.code)
        assertEquals("DUPLICATE_SKU", conflictEx.trailers?.get(ERROR_CODE_KEY))
        assertEquals("CONFLICT", conflictEx.trailers?.get(ERROR_CATEGORY_KEY))

        reserveHandler = { throw InsufficientStockException(productId, requested = 9, available = 2) }
        val stockEx = assertThrows<StatusRuntimeException> {
            stub.reserveStock(
                ReserveStockGrpcRequest.newBuilder()
                    .setProductId(productId.toString())
                    .setQuantity(9)
                    .build(),
            )
        }
        assertEquals(Status.Code.FAILED_PRECONDITION, stockEx.status.code)
        assertEquals("INSUFFICIENT_STOCK", stockEx.trailers?.get(ERROR_CODE_KEY))
        assertEquals("BUSINESS_RULE", stockEx.trailers?.get(ERROR_CATEGORY_KEY))
    }

    @Test
    fun `deve traduzir OptimisticLockingFailureException para ABORTED e erro inesperado para INTERNAL sem expor detalhes internos`() {
        val productId = UUID.randomUUID()

        reserveHandler = { throw OptimisticLockingFailureException("versão obsoleta no banco") }
        val abortedEx = assertThrows<StatusRuntimeException> {
            stub.reserveStock(
                ReserveStockGrpcRequest.newBuilder()
                    .setProductId(productId.toString())
                    .setQuantity(1)
                    .build(),
            )
        }
        assertEquals(Status.Code.ABORTED, abortedEx.status.code)

        getHandler = { throw IllegalStateException("segredo-interno-stacktrace") }
        val internalEx = assertThrows<StatusRuntimeException> {
            stub.getProduct(GetProductGrpcRequest.newBuilder().setProductId(productId.toString()).build())
        }
        assertEquals(Status.Code.INTERNAL, internalEx.status.code)
        assertFalse(internalEx.status.description.orEmpty().contains("segredo-interno-stacktrace"))
    }

    private fun sampleProductResult(
        id: UUID = UUID.randomUUID(),
        sku: String = "SAMPLE-01",
        name: String = "Produto Exemplo",
        category: String = "ELECTRONICS",
        priceInCents: Long = 10_000L,
        currency: String = "BRL",
        stockQuantity: Int = 10,
    ): ProductResult = ProductResult(
        id = id,
        sku = sku,
        name = name,
        category = category,
        priceInCents = priceInCents,
        currency = currency,
        stockQuantity = stockQuantity,
        createdAt = Instant.parse("2026-12-13T10:00:00Z"),
    )

    private class GlobalExceptionHandlerServerInterceptor(
        private val handler: GlobalGrpcExceptionHandler,
    ) : ServerInterceptor {
        override fun <ReqT : Any?, RespT : Any?> interceptCall(
            call: ServerCall<ReqT, RespT>,
            headers: Metadata,
            next: ServerCallHandler<ReqT, RespT>,
        ): ServerCall.Listener<ReqT> {
            val delegate = next.startCall(call, headers)
            return object : ForwardingServerCallListener.SimpleForwardingServerCallListener<ReqT>(delegate) {
                override fun onHalfClose() {
                    try {
                        super.onHalfClose()
                    } catch (throwable: Throwable) {
                        val statusException = handler.handleException(throwable)
                        call.close(statusException.status, statusException.trailers ?: Metadata())
                    }
                }
            }
        }
    }

    private companion object {
        private val ERROR_CODE_KEY: Metadata.Key<String> =
            Metadata.Key.of("error-code", Metadata.ASCII_STRING_MARSHALLER)
        private val ERROR_CATEGORY_KEY: Metadata.Key<String> =
            Metadata.Key.of("error-category", Metadata.ASCII_STRING_MARSHALLER)
    }
}
