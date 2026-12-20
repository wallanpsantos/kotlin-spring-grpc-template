package com.example.kotlin_spring_grpc_template.performance

import com.example.contracts.product.v1.CreateProductGrpcRequest
import com.example.contracts.product.v1.GetProductGrpcRequest
import com.example.contracts.product.v1.ProductCatalogServiceGrpc
import com.example.contracts.product.v1.ProductCategoryProto
import com.example.contracts.product.v1.ReserveStockGrpcRequest
import com.example.contracts.product.v1.StreamProductsGrpcRequest
import com.example.kotlin_spring_grpc_template.TestcontainersConfiguration
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.BatchPreparedStatementSetter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import tools.jackson.databind.ObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.PreparedStatement
import java.sql.Timestamp
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Guardrails determinísticos de regressão de performance (Step 5: GUARD).
 *
 * Executado em toda execução padrão de `.\gradlew.bat check`. Evita budgets frágeis de tempo de CPU
 * e valida invariantes estruturais objetivas: contagem de SQLs por fluxo, uso de índices no PostgreSQL
 * e ausência de falhas de contenção concorrente na reserva de estoque.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestGrpcTransport
@Import(TestcontainersConfiguration::class, SqlCaptureTestConfig::class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PerformanceGuardTest {

    @LocalServerPort
    private var serverPort: Int = 0

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var productStub: ProductCatalogServiceGrpc.ProductCatalogServiceBlockingStub

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Autowired
    private lateinit var sqlRecorder: SqlRecorder

    private lateinit var httpClient: HttpClient
    private lateinit var sampleProductId: UUID

    @BeforeAll
    fun prepareLightDataset() {
        jdbcTemplate.execute("TRUNCATE TABLE orders, products")

        val insertSql = """
            INSERT INTO products (id, sku, name, category, price_in_cents, currency, stock_quantity, created_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        """.trimIndent()

        var firstId: UUID? = null
        val baseCreatedAt = Instant.parse("2026-01-01T00:00:00Z")
        var offset = 0
        while (offset < GUARD_SEED_SIZE) {
            val end = (offset + GUARD_BATCH_SIZE).coerceAtMost(GUARD_SEED_SIZE)
            val batchSize = end - offset
            val batchOffset = offset
            jdbcTemplate.batchUpdate(
                insertSql,
                object : BatchPreparedStatementSetter {
                    override fun setValues(ps: PreparedStatement, i: Int) {
                        val index = batchOffset + i
                        val id = UUID.randomUUID()
                        if (index == 0) {
                            firstId = id
                        }
                        val mod = index % 20
                        val category = when {
                            mod in 0..9 -> "ELECTRONICS"
                            mod in 10..15 -> "BOOKS"
                            mod in 16..18 -> "HOME"
                            else -> "OTHER"
                        }
                        ps.setObject(1, id)
                        ps.setString(2, "GUARD-SKU-%05d".format(Locale.ROOT, index))
                        ps.setString(3, "Produto Guard %05d".format(Locale.ROOT, index))
                        ps.setString(4, category)
                        ps.setLong(5, 10_000L + (index % 100) * 100L)
                        ps.setString(6, "BRL")
                        ps.setInt(7, 1_000)
                        ps.setTimestamp(8, Timestamp.from(baseCreatedAt.plusSeconds(index.toLong())))
                        ps.setLong(9, 0L)
                    }

                    override fun getBatchSize(): Int = batchSize
                },
            )
            offset = end
        }

        sampleProductId = firstId ?: error("Falha ao inicializar produto de amostra.")
        jdbcTemplate.execute("ANALYZE products")
        jdbcTemplate.execute("ANALYZE orders")

        httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build()
    }

    @AfterAll
    fun cleanup() {
        jdbcTemplate.execute("TRUNCATE TABLE orders, products")
        if (::httpClient.isInitialized) {
            httpClient.close()
        }
    }

    @Test
    fun `deve respeitar o orcamento exato de SQLs por fluxo`() {
        // Warm-up prévio de 1 chamada para estabilizar caches de contexto/Hibernate.
        createProductGrpc("GUARD-WARM-GRPC")
        createProductRest("GUARD-WARM-REST")
        getProductGrpc(sampleProductId)
        listProductsRest(null)
        streamProductsGrpc(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_UNSPECIFIED)
        reserveStockGrpc(sampleProductId, 1)
        val warmOrderId = placeOrderRest(sampleProductId, 1)
        getOrderRest(warmOrderId)

        val (_, createGrpcSqls) = sqlRecorder.capture {
            createProductGrpc("GUARD-AUDIT-GRPC")
        }
        assertEquals(1, createGrpcSqls.size, "CreateProduct gRPC deve executar exatamente 1 SQL: $createGrpcSqls")

        val (_, createRestSqls) = sqlRecorder.capture {
            val response = createProductRest("GUARD-AUDIT-REST")
            assertEquals(201, response.statusCode())
        }
        assertEquals(1, createRestSqls.size, "CreateProduct REST deve executar exatamente 1 SQL: $createRestSqls")

        val (_, getProductSqls) = sqlRecorder.capture {
            getProductGrpc(sampleProductId)
        }
        assertEquals(1, getProductSqls.size, "GetProduct gRPC deve executar exatamente 1 SQL: $getProductSqls")

        val (_, listSqls) = sqlRecorder.capture {
            val response = listProductsRest(null)
            assertEquals(200, response.statusCode())
        }
        assertEquals(2, listSqls.size, "ListProducts REST paginado deve executar exatamente 2 SQLs: $listSqls")

        val (_, streamAllSqls) = sqlRecorder.capture {
            val items = streamProductsGrpc(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_UNSPECIFIED)
            assertEquals(20, items.size)
        }
        assertEquals(1, streamAllSqls.size, "StreamProducts sem filtro deve executar 1 SQL (sem COUNT): $streamAllSqls")

        val (_, streamCatSqls) = sqlRecorder.capture {
            val items = streamProductsGrpc(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
            assertEquals(20, items.size)
        }
        assertEquals(1, streamCatSqls.size, "StreamProducts filtrado deve executar 1 SQL (sem COUNT): $streamCatSqls")

        val (_, reserveSqls) = sqlRecorder.capture {
            reserveStockGrpc(sampleProductId, 1)
        }
        assertEquals(1, reserveSqls.size, "ReserveStock gRPC deve executar exatamente 1 SQL: $reserveSqls")

        var createdOrderId = ""
        val (_, placeOrderSqls) = sqlRecorder.capture {
            createdOrderId = placeOrderRest(sampleProductId, 1)
        }
        assertEquals(
            2,
            placeOrderSqls.size,
            "PlaceOrder ponta a ponta deve executar exatamente 2 SQLs: $placeOrderSqls"
        )

        val (_, getOrderSqls) = sqlRecorder.capture {
            val response = getOrderRest(createdOrderId)
            assertEquals(200, response.statusCode())
        }
        assertEquals(1, getOrderSqls.size, "GetOrder REST deve executar exatamente 1 SQL: $getOrderSqls")

        log.info("Guardrail de contagem de SQLs validado com sucesso para todos os fluxos.")
    }

    @Test
    fun `deve usar indices compostos de listagem sem Seq Scan nem Sort no PostgreSQL`() {
        val allPlan = jdbcTemplate.queryForList(
            """
            EXPLAIN (FORMAT TEXT)
            SELECT id, category, created_at, currency, name, price_in_cents, sku, stock_quantity, version
            FROM products
            ORDER BY created_at ASC, id ASC
            LIMIT 20
            """.trimIndent(),
            String::class.java,
        ).joinToString("\n")

        assertTrue(
            allPlan.contains("idx_products_created_at_id"),
            "Plano sem filtro deve usar idx_products_created_at_id:\n$allPlan"
        )
        assertFalse(allPlan.contains("Seq Scan"), "Plano sem filtro não deve fazer Seq Scan:\n$allPlan")
        assertFalse(allPlan.contains("Sort"), "Plano sem filtro não deve conter nó Sort:\n$allPlan")

        val dominantCategoryPlan = jdbcTemplate.queryForList(
            """
            EXPLAIN (FORMAT TEXT)
            SELECT id, category, created_at, currency, name, price_in_cents, sku, stock_quantity, version
            FROM products
            WHERE category = 'ELECTRONICS'
            ORDER BY created_at ASC, id ASC
            LIMIT 20
            """.trimIndent(),
            String::class.java,
        ).joinToString("\n")

        assertTrue(
            dominantCategoryPlan.contains("Index Scan") &&
                    (dominantCategoryPlan.contains("idx_products_created_at_id") ||
                            dominantCategoryPlan.contains("idx_products_category_created_at_id")),
            "Plano ELECTRONICS deve usar Index Scan sem Sort:\n$dominantCategoryPlan",
        )
        assertFalse(
            dominantCategoryPlan.contains("Seq Scan"),
            "Plano ELECTRONICS não deve fazer Seq Scan:\n$dominantCategoryPlan"
        )
        assertFalse(
            dominantCategoryPlan.contains("Sort"),
            "Plano ELECTRONICS não deve conter nó Sort:\n$dominantCategoryPlan"
        )

        val rareCategoryPlan = jdbcTemplate.queryForList(
            """
            EXPLAIN (FORMAT TEXT)
            SELECT id, category, created_at, currency, name, price_in_cents, sku, stock_quantity, version
            FROM products
            WHERE category = 'OTHER'
            ORDER BY created_at ASC, id ASC
            LIMIT 20
            """.trimIndent(),
            String::class.java,
        ).joinToString("\n")

        assertTrue(
            rareCategoryPlan.contains("idx_products_category_created_at_id"),
            "Plano categoria rara OTHER deve usar idx_products_category_created_at_id:\n$rareCategoryPlan",
        )
        assertFalse(rareCategoryPlan.contains("Seq Scan"), "Plano OTHER não deve fazer Seq Scan:\n$rareCategoryPlan")
        assertFalse(rareCategoryPlan.contains("Sort"), "Plano OTHER não deve conter nó Sort:\n$rareCategoryPlan")
    }

    @Test
    fun `deve concluir 16 pedidos concorrentes no mesmo produto sem falhas de contencao`() {
        val hotProduct = createProductGrpc("GUARD-HOT-${UUID.randomUUID().toString().take(8)}", initialStock = 100)
        val hotProductId = UUID.fromString(hotProduct.id)

        val statuses = ConcurrentHashMap<Int, AtomicInteger>()
        val ready = CountDownLatch(16)
        val startGate = CountDownLatch(1)

        Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            val futures = (0 until 16).map {
                executor.submit {
                    ready.countDown()
                    assertTrue(startGate.await(10, TimeUnit.SECONDS))
                    val response = sendPlaceOrder(hotProductId, 1)
                    statuses.computeIfAbsent(response.statusCode()) { AtomicInteger(0) }.incrementAndGet()
                }
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS))
            startGate.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
        }

        assertEquals(16, statuses[201]?.get() ?: 0, "Todas as 16 chamadas concorrentes devem retornar 201: $statuses")
        assertEquals(0, statuses[503]?.get() ?: 0, "Não deve haver falhas 503 por contenção: $statuses")
        assertEquals(0, statuses[409]?.get() ?: 0, "Não deve haver falhas 409 por contenção: $statuses")
        assertEquals(0, statuses[500]?.get() ?: 0, "Não deve haver falhas 500: $statuses")

        val finalStock = jdbcTemplate.queryForObject(
            "SELECT stock_quantity FROM products WHERE id = ?",
            Int::class.java,
            hotProductId,
        )
        assertEquals(84, finalStock, "O estoque final após 16 reservas unitárias deve ser exatamente 84.")
    }

    @Test
    fun `deve impedir overselling em 16 pedidos concorrentes quando estoque inicial for menor que concorrencia`() {
        val scarceProduct = createProductGrpc("GUARD-OVERSELL-${UUID.randomUUID().toString().take(8)}", initialStock = 5)
        val scarceProductId = UUID.fromString(scarceProduct.id)

        val statuses = ConcurrentHashMap<Int, AtomicInteger>()
        val ready = CountDownLatch(16)
        val startGate = CountDownLatch(1)

        Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            val futures = (0 until 16).map {
                executor.submit {
                    ready.countDown()
                    assertTrue(startGate.await(10, TimeUnit.SECONDS))
                    val response = sendPlaceOrder(scarceProductId, 1)
                    statuses.computeIfAbsent(response.statusCode()) { AtomicInteger(0) }.incrementAndGet()
                }
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS))
            startGate.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
        }

        assertEquals(5, statuses[201]?.get() ?: 0, "Exatamente 5 pedidos devem ser confirmados: $statuses")
        assertEquals(11, statuses[422]?.get() ?: 0, "Exatamente 11 pedidos devem receber 422 por estoque insuficiente: $statuses")
        assertEquals(0, statuses[503]?.get() ?: 0, "Não deve haver falhas 503 por contenção: $statuses")
        assertEquals(0, statuses[409]?.get() ?: 0, "Não deve haver falhas 409 por contenção: $statuses")
        assertEquals(0, statuses[500]?.get() ?: 0, "Não deve haver falhas 500: $statuses")

        val finalStock = jdbcTemplate.queryForObject(
            "SELECT stock_quantity FROM products WHERE id = ?",
            Int::class.java,
            scarceProductId,
        )
        val persistedOrders = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM orders WHERE product_id = ?",
            Int::class.java,
            scarceProductId,
        )
        assertEquals(0, finalStock)
        assertEquals(5, persistedOrders)
    }

    private fun createProductGrpc(sku: String, initialStock: Int = 50) =
        productStub.createProduct(
            CreateProductGrpcRequest.newBuilder()
                .setSku(sku)
                .setName("Produto $sku")
                .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                .setPriceInCents(19_900L)
                .setCurrency("BRL")
                .setInitialStock(initialStock)
                .build(),
        )

    private fun getProductGrpc(productId: UUID) =
        productStub.getProduct(
            GetProductGrpcRequest.newBuilder()
                .setProductId(productId.toString())
                .build(),
        )

    private fun reserveStockGrpc(productId: UUID, quantity: Int) =
        productStub.reserveStock(
            ReserveStockGrpcRequest.newBuilder()
                .setProductId(productId.toString())
                .setQuantity(quantity)
                .build(),
        )

    private fun streamProductsGrpc(category: ProductCategoryProto) =
        productStub.streamProducts(
            StreamProductsGrpcRequest.newBuilder()
                .setCategoryFilter(category)
                .setMaxResults(20)
                .build(),
        ).asSequence().toList()

    private fun createProductRest(sku: String): HttpResponse<String> {
        val payload = """
            {
              "sku": "$sku",
              "name": "Produto REST $sku",
              "category": "ELECTRONICS",
              "priceInCents": 19900,
              "currency": "BRL",
              "initialStock": 50
            }
        """.trimIndent()
        val request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:$serverPort/api/v1/products"))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun listProductsRest(category: String?): HttpResponse<String> {
        val query = if (category != null) "category=$category&page=0&size=20" else "page=0&size=20"
        val request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:$serverPort/api/v1/products?$query"))
            .timeout(Duration.ofSeconds(10))
            .GET()
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun sendPlaceOrder(productId: UUID, quantity: Int): HttpResponse<String> {
        val payload = """{"productId":"$productId","quantity":$quantity}"""
        val request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:$serverPort/api/v1/orders"))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun placeOrderRest(productId: UUID, quantity: Int): String {
        val response = sendPlaceOrder(productId, quantity)
        assertEquals(201, response.statusCode())
        return objectMapper.readTree(response.body()).get("id").asString()
    }

    private fun getOrderRest(orderId: String): HttpResponse<String> {
        val request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:$serverPort/api/v1/orders/$orderId"))
            .timeout(Duration.ofSeconds(10))
            .GET()
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private companion object {
        private const val GUARD_SEED_SIZE = 2_000
        private const val GUARD_BATCH_SIZE = 1_000
        private val log = LoggerFactory.getLogger(PerformanceGuardTest::class.java)
    }
}
