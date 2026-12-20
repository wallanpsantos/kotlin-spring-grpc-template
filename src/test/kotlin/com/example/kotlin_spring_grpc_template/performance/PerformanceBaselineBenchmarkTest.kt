package com.example.kotlin_spring_grpc_template.performance

import com.example.contracts.product.v1.CreateProductGrpcRequest
import com.example.contracts.product.v1.GetProductGrpcRequest
import com.example.contracts.product.v1.ProductCatalogServiceGrpc
import com.example.contracts.product.v1.ProductCategoryProto
import com.example.contracts.product.v1.ReserveStockGrpcRequest
import com.example.contracts.product.v1.StreamProductsGrpcRequest
import com.example.kotlin_spring_grpc_template.TestcontainersConfiguration
import com.zaxxer.hikari.HikariDataSource
import io.micrometer.core.instrument.MeterRegistry
import jakarta.persistence.EntityManagerFactory
import org.hibernate.SessionFactory
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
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
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.sql.PreparedStatement
import java.sql.Timestamp
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource
import kotlin.math.ceil
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Benchmark reproduzível de baseline (Step 1: MEASURE).
 *
 * Isolado do ciclo padrão de testes via `@EnabledIfEnvironmentVariable(named = "PERF_BENCHMARK", matches = "true")`
 * para manter `.\gradlew.bat check` rápido e permitir medições idênticas antes e depois de cada experimento.
 */
@EnabledIfEnvironmentVariable(named = "PERF_BENCHMARK", matches = "true")
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.jpa.properties.hibernate.generate_statistics=true"],
)
@AutoConfigureTestGrpcTransport
@Import(TestcontainersConfiguration::class, SqlCaptureTestConfig::class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class PerformanceBaselineBenchmarkTest {

    @LocalServerPort
    private var serverPort: Int = 0

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var productStub: ProductCatalogServiceGrpc.ProductCatalogServiceBlockingStub

    @Autowired
    private lateinit var entityManagerFactory: EntityManagerFactory

    @Autowired
    private lateinit var dataSource: DataSource

    @Autowired
    private lateinit var meterRegistry: MeterRegistry

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Autowired
    private lateinit var sqlRecorder: SqlRecorder

    private val sessionFactory: SessionFactory by lazy {
        entityManagerFactory.unwrap(SessionFactory::class.java)
    }

    private lateinit var httpClient: HttpClient
    private lateinit var sampleProductId: UUID
    private lateinit var distinctProductIds: List<UUID>

    private val report = StringBuilder()
    private val skuSequence = AtomicInteger(0)

    @BeforeAll
    fun prepareDataset() {
        log.info("Iniciando preparação determinística de {} produtos para baseline de performance.", SEED_SIZE)
        jdbcTemplate.execute("TRUNCATE TABLE orders, products")

        val generatedIds = ArrayList<UUID>(32)
        val baseCreatedAt = Instant.parse("2026-01-01T00:00:00Z")
        val insertSql = """
            INSERT INTO products (id, sku, name, category, price_in_cents, currency, stock_quantity, created_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        """.trimIndent()

        var offset = 0
        while (offset < SEED_SIZE) {
            val end = (offset + BATCH_SIZE).coerceAtMost(SEED_SIZE)
            val batchSize = end - offset
            val batchOffset = offset
            jdbcTemplate.batchUpdate(
                insertSql,
                object : BatchPreparedStatementSetter {
                    override fun setValues(ps: PreparedStatement, i: Int) {
                        val index = batchOffset + i
                        val id = UUID.randomUUID()
                        if (index < 32) {
                            generatedIds.add(id)
                        }
                        val mod = index % 20
                        val category = when {
                            mod in 0..9 -> "ELECTRONICS"
                            mod in 10..15 -> "BOOKS"
                            mod in 16..18 -> "HOME"
                            else -> "OTHER"
                        }
                        ps.setObject(1, id)
                        ps.setString(2, "PERF-SKU-%05d".format(Locale.ROOT, index))
                        ps.setString(3, "Produto Benchmark %05d".format(Locale.ROOT, index))
                        ps.setString(4, category)
                        ps.setLong(5, 10_000L + (index % 500) * 100L)
                        ps.setString(6, "BRL")
                        ps.setInt(7, INITIAL_BENCHMARK_STOCK)
                        ps.setTimestamp(8, Timestamp.from(baseCreatedAt.plusSeconds(index.toLong())))
                        ps.setLong(9, 0L)
                    }

                    override fun getBatchSize(): Int = batchSize
                },
            )
            offset = end
        }

        sampleProductId = generatedIds.first()
        distinctProductIds = generatedIds.toList()

        jdbcTemplate.execute("ANALYZE products")
        jdbcTemplate.execute("ANALYZE orders")

        httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build()

        appendHeader()
        log.info("Dataset preparado e estatísticas ANALYZE atualizadas no PostgreSQL.")
    }

    @AfterAll
    fun writeReportAndCleanup() {
        try {
            val reportPath = Path.of("build", "reports", "performance", "baseline-report.txt")
            Files.createDirectories(reportPath.parent)
            Files.writeString(reportPath, report.toString(), StandardCharsets.UTF_8)
            log.info("Relatório de baseline gravado em {}.", reportPath.toAbsolutePath())
        } finally {
            jdbcTemplate.execute("TRUNCATE TABLE orders, products")
            if (::httpClient.isInitialized) {
                httpClient.close()
            }
        }
    }

    @Test
    @Order(1)
    fun `bloco 1 - auditoria exata de SQLs por fluxo`() {
        log.info("Executando Bloco 1: Auditoria exata de SQLs por fluxo.")
        appendSection("BLOCO 1 — AUDITORIA EXATA DE SQLS POR FLUXO (COM WARM-UP PRÉVIO)")

        // Warm-up prévio (1 execução por fluxo) fora da captura para aquecer planos/caches.
        val warmGrpcOrderProductId = sampleProductId
        createProductGrpc("WARM-GRPC-01")
        createProductRest("WARM-REST-01")
        getProductGrpc(sampleProductId)
        listProductsRest(category = null)
        listProductsRest(category = "ELECTRONICS")
        streamProductsGrpc(category = ProductCategoryProto.PRODUCT_CATEGORY_PROTO_UNSPECIFIED, maxResults = 20)
        streamProductsGrpc(category = ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS, maxResults = 20)
        reserveStockGrpc(warmGrpcOrderProductId, 1)
        val warmOrderId = placeOrderRest(warmGrpcOrderProductId, 1)
        getOrderRest(warmOrderId)

        auditFlow("1. CreateProduct (gRPC Unary)") {
            val created = createProductGrpc("AUDIT-GRPC-01")
            assertEquals("AUDIT-GRPC-01", created.sku)
        }

        auditFlow("2. CreateProduct (REST POST /api/v1/products)") {
            val response = createProductRest("AUDIT-REST-01")
            assertEquals(201, response.statusCode())
        }

        auditFlow("3. GetProduct (gRPC Unary)") {
            val fetched = getProductGrpc(sampleProductId)
            assertEquals(sampleProductId.toString(), fetched.id)
        }

        auditFlow("4. ListProducts sem filtro (REST GET /api/v1/products?page=0&size=20)") {
            val response = listProductsRest(category = null)
            assertEquals(200, response.statusCode())
            assertEquals(20, objectMapper.readTree(response.body()).get("items").size())
        }

        auditFlow("5. ListProducts filtrado category=ELECTRONICS (REST)") {
            val response = listProductsRest(category = "ELECTRONICS")
            assertEquals(200, response.statusCode())
            assertEquals(20, objectMapper.readTree(response.body()).get("items").size())
        }

        auditFlow("6. StreamProducts sem filtro (gRPC maxResults=20)") {
            val items = streamProductsGrpc(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_UNSPECIFIED, 20)
            assertEquals(20, items.size)
        }

        auditFlow("7. StreamProducts filtrado ELECTRONICS (gRPC maxResults=20)") {
            val items = streamProductsGrpc(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS, 20)
            assertEquals(20, items.size)
        }

        auditFlow("8. ReserveStock (gRPC Unary, quantity=1)") {
            val reserved = reserveStockGrpc(sampleProductId, 1)
            assertTrue(reserved.stockQuantity >= 0)
        }

        var auditedOrderId = ""
        auditFlow("9. PlaceOrder (REST POST /api/v1/orders -> gRPC -> Postgres)") {
            auditedOrderId = placeOrderRest(sampleProductId, 1)
            assertTrue(auditedOrderId.isNotBlank())
        }

        auditFlow("10. GetOrder (REST GET /api/v1/orders/{id})") {
            val response = getOrderRest(auditedOrderId)
            assertEquals(200, response.statusCode())
            assertEquals(auditedOrderId, objectMapper.readTree(response.body()).get("id").asString())
        }
    }

    @Test
    @Order(2)
    fun `bloco 2 - planos reais do PostgreSQL 18 com EXPLAIN ANALYZE BUFFERS`() {
        log.info("Executando Bloco 2: Planos EXPLAIN (ANALYZE, BUFFERS) no PostgreSQL 18.4.")
        appendSection("BLOCO 2 — PLANOS REAIS DO POSTGRESQL 18.4 (EXPLAIN ANALYZE, BUFFERS)")

        val queries = listOf(
            "Q1. Página inicial sem filtro (OFFSET 0)" to
                    "EXPLAIN (ANALYZE, BUFFERS) SELECT id, category, created_at, currency, name, price_in_cents, sku, stock_quantity, version FROM products ORDER BY created_at ASC, id ASC LIMIT 20 OFFSET 0",
            "Q2. Página profunda sem filtro (OFFSET 2000)" to
                    "EXPLAIN (ANALYZE, BUFFERS) SELECT id, category, created_at, currency, name, price_in_cents, sku, stock_quantity, version FROM products ORDER BY created_at ASC, id ASC LIMIT 20 OFFSET 2000",
            "Q3. Filtro categoria dominante ELECTRONICS (50%)" to
                    "EXPLAIN (ANALYZE, BUFFERS) SELECT id, category, created_at, currency, name, price_in_cents, sku, stock_quantity, version FROM products WHERE category = 'ELECTRONICS' ORDER BY created_at ASC, id ASC LIMIT 20 OFFSET 0",
            "Q4. Filtro categoria rara OTHER (5%)" to
                    "EXPLAIN (ANALYZE, BUFFERS) SELECT id, category, created_at, currency, name, price_in_cents, sku, stock_quantity, version FROM products WHERE category = 'OTHER' ORDER BY created_at ASC, id ASC LIMIT 20 OFFSET 0",
            "Q5. Count total sem filtro" to
                    "EXPLAIN (ANALYZE, BUFFERS) SELECT count(id) FROM products",
            "Q6. Count filtrado ELECTRONICS (50%)" to
                    "EXPLAIN (ANALYZE, BUFFERS) SELECT count(id) FROM products WHERE category = 'ELECTRONICS'",
            "Q7. Count filtrado OTHER (5%)" to
                    "EXPLAIN (ANALYZE, BUFFERS) SELECT count(id) FROM products WHERE category = 'OTHER'",
            "Q8. Checagem de SKU único" to
                    "EXPLAIN (ANALYZE, BUFFERS) SELECT 1 FROM products WHERE sku = 'PERF-SKU-00001' LIMIT 1",
            "Q9. Busca por PK (id)" to
                    "EXPLAIN (ANALYZE, BUFFERS) SELECT id, category, created_at, currency, name, price_in_cents, sku, stock_quantity, version FROM products WHERE id = '$sampleProductId'::uuid",
        )

        queries.forEach { (label, sql) ->
            val planLines = jdbcTemplate.queryForList(sql, String::class.java)
            report.appendLine("### $label")
            report.appendLine("SQL: $sql")
            planLines.forEach { line -> report.appendLine("  $line") }
            report.appendLine()
        }
    }

    @Test
    @Order(3)
    fun `bloco 3 - latencia sequencial em 3 rodadas independentes`() {
        log.info("Executando Bloco 3: Latência sequencial (15 warm-up + 3x50 iterações por cenário).")
        appendSection("BLOCO 3 — LATÊNCIA SEQUENCIAL (WARM-UP=15, 3 RODADAS x 50 ITERAÇÕES, NEAREST-RANK ms)")

        // Garante recorder desligado para não adicionar overhead nas medições de tempo.
        assertTrue(!sqlRecorder.isRecording(), "O SqlRecorder deve permanecer desativado durante o Bloco 3.")

        benchmarkSequential("1. CreateProduct (gRPC Unary)") { iter ->
            val sku = "BENCH-WR-${skuSequence.incrementAndGet()}-$iter"
            val created = createProductGrpc(sku)
            assertEquals(sku, created.sku)
        }

        benchmarkSequential("2. ListProducts REST sem filtro (page=0&size=20)") {
            val response = listProductsRest(category = null)
            assertEquals(200, response.statusCode())
            assertEquals(20, objectMapper.readTree(response.body()).get("items").size())
        }

        benchmarkSequential("3. ListProducts REST category=ELECTRONICS (page=0&size=20)") {
            val response = listProductsRest(category = "ELECTRONICS")
            assertEquals(200, response.statusCode())
            assertEquals(20, objectMapper.readTree(response.body()).get("items").size())
        }

        benchmarkSequential("4. ListProducts REST category=OTHER (page=0&size=20)") {
            val response = listProductsRest(category = "OTHER")
            assertEquals(200, response.statusCode())
            assertEquals(20, objectMapper.readTree(response.body()).get("items").size())
        }

        benchmarkSequential("5. StreamProducts gRPC sem filtro (maxResults=20)") {
            val items = streamProductsGrpc(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_UNSPECIFIED, 20)
            assertEquals(20, items.size)
        }

        benchmarkSequential("6. StreamProducts gRPC category=ELECTRONICS (maxResults=20)") {
            val items = streamProductsGrpc(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS, 20)
            assertEquals(20, items.size)
        }

        benchmarkSequential("7. StreamProducts gRPC category=OTHER (maxResults=20)") {
            val items = streamProductsGrpc(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_OTHER, 20)
            assertEquals(20, items.size)
        }

        benchmarkSequential("8. PlaceOrder REST ponta a ponta (32 produtos distintos)") { iter ->
            val targetId = distinctProductIds[iter % distinctProductIds.size]
            val orderId = placeOrderRest(targetId, 1)
            assertTrue(orderId.isNotBlank())
        }
    }

    @Test
    @Order(4)
    fun `bloco 4 - carga concorrente com Virtual Threads e HikariCP`() {
        log.info("Executando Bloco 4: Carga concorrente (4A contenção, 4B distribuída, 4C mista).")
        appendSection("BLOCO 4 — CARGA CONCORRENTE (VIRTUAL THREADS + HIKARICP + OPTIMISTIC LOCKING)")

        val stats = sessionFactory.statistics
        val hikariMaxPool = resolveHikariMaximumPoolSize()
        report.appendLine("HikariCP maximumPoolSize configurado/ativo: ${hikariMaxPool ?: "não resolvido"}")
        report.appendLine()

        // Cenário 4A — Alta contenção no mesmo produto (32 Virtual Threads x 1 requisição cada, 3 rodadas)
        report.appendLine("### Cenário 4A — Alta contenção no mesmo produto (32 VTs simultâneas, 3 rodadas)")
        for (round in 1..3) {
            val hotProductSku = "HOT-CONTENTION-R$round-${skuSequence.incrementAndGet()}"
            val hotProduct = createProductGrpc(hotProductSku, initialStock = 1000)
            val hotProductId = UUID.fromString(hotProduct.id)

            val optimisticBefore = stats.optimisticFailureCount
            val statuses = ConcurrentHashMap<Int, AtomicInteger>()
            val latenciesMs = CopyOnWriteArrayList<Double>()
            val ready = CountDownLatch(32)
            val startGate = CountDownLatch(1)

            val wallStart = System.nanoTime()
            Executors.newVirtualThreadPerTaskExecutor().use { executor ->
                val futures = (0 until 32).map {
                    executor.submit {
                        ready.countDown()
                        startGate.await()
                        val reqStart = System.nanoTime()
                        val response = sendPlaceOrderRequest(hotProductId, 1)
                        val elapsedMs = (System.nanoTime() - reqStart) / 1_000_000.0
                        latenciesMs.add(elapsedMs)
                        statuses.computeIfAbsent(response.statusCode()) { AtomicInteger(0) }.incrementAndGet()
                    }
                }
                ready.await()
                startGate.countDown()
                futures.forEach { it.get() }
            }
            val wallMs = (System.nanoTime() - wallStart) / 1_000_000.0
            val optimisticDelta = stats.optimisticFailureCount - optimisticBefore

            val count201 = statuses[201]?.get() ?: 0
            val finalStock = jdbcTemplate.queryForObject(
                "SELECT stock_quantity FROM products WHERE id = ?",
                Int::class.java,
                hotProductId,
            ) ?: error("Produto de contenção não encontrado após rajada.")
            assertEquals(1000 - count201, finalStock, "Integridade de estoque violada na rodada $round do 4A.")

            val sorted = latenciesMs.sorted()
            val statusSummary =
                statuses.entries.sortedBy { it.key }.joinToString(", ") { "${it.key}=${it.value.get()}" }
            report.appendLine(
                "  R$round: status=[$statusSummary], optimisticFailures=$optimisticDelta, estoqueFinal=$finalStock (esperado=${1000 - count201}), " +
                        "wall=${fmt(wallMs)}ms, p50=${fmt(percentile(sorted, 0.50))}ms, " +
                        "p95=${fmt(percentile(sorted, 0.95))}ms, p99=${fmt(percentile(sorted, 0.99))}ms",
            )
        }
        report.appendLine()

        // Cenário 4B — Concorrência distribuída (32 produtos distintos x 4 chamadas por thread = 128 req/rodada)
        report.appendLine("### Cenário 4B — Concorrência distribuída (32 produtos distintos x 4 chamadas = 128 req/rodada)")
        for (round in 1..3) {
            val acquireBefore = readHikariMetricsSnapshot()
            val statuses = ConcurrentHashMap<Int, AtomicInteger>()
            val latenciesMs = CopyOnWriteArrayList<Double>()
            val ready = CountDownLatch(32)
            val startGate = CountDownLatch(1)

            val wallStart = System.nanoTime()
            Executors.newVirtualThreadPerTaskExecutor().use { executor ->
                val futures = (0 until 32).map { threadIdx ->
                    val targetId = distinctProductIds[threadIdx]
                    executor.submit {
                        ready.countDown()
                        startGate.await()
                        repeat(4) {
                            val reqStart = System.nanoTime()
                            val response = sendPlaceOrderRequest(targetId, 1)
                            val elapsedMs = (System.nanoTime() - reqStart) / 1_000_000.0
                            latenciesMs.add(elapsedMs)
                            statuses.computeIfAbsent(response.statusCode()) { AtomicInteger(0) }.incrementAndGet()
                        }
                    }
                }
                ready.await()
                startGate.countDown()
                futures.forEach { it.get() }
            }
            val wallMs = (System.nanoTime() - wallStart) / 1_000_000.0
            val acquireAfter = readHikariMetricsSnapshot()

            val totalRequests = 128
            val count201 = statuses[201]?.get() ?: 0
            assertEquals(totalRequests, count201, "Esperava 128 respostas 201 no Cenário 4B (sem contenção).")
            val throughput = totalRequests / (wallMs / 1000.0)
            val sorted = latenciesMs.sorted()
            val statusSummary =
                statuses.entries.sortedBy { it.key }.joinToString(", ") { "${it.key}=${it.value.get()}" }

            report.appendLine(
                "  R$round: status=[$statusSummary], throughput=${fmt(throughput)} req/s, wall=${fmt(wallMs)}ms, " +
                        "p50=${fmt(percentile(sorted, 0.50))}ms, p95=${fmt(percentile(sorted, 0.95))}ms, p99=${
                            fmt(
                                percentile(sorted, 0.99)
                            )
                        }ms",
            )
            report.appendLine("      Hikari antes: $acquireBefore")
            report.appendLine("      Hikari depois: $acquireAfter")
        }
        report.appendLine()

        // Cenário 4C — Carga mista (24 Virtual Threads: 8 ListProducts REST, 8 StreamProducts gRPC, 8 PlaceOrder REST)
        report.appendLine("### Cenário 4C — Carga mista (24 VTs x 5 operações = 120 req/rodada, 3 rodadas)")
        for (round in 1..3) {
            val listLatencies = CopyOnWriteArrayList<Double>()
            val streamLatencies = CopyOnWriteArrayList<Double>()
            val orderLatencies = CopyOnWriteArrayList<Double>()
            val errors = AtomicInteger(0)
            val ready = CountDownLatch(24)
            val startGate = CountDownLatch(1)

            val wallStart = System.nanoTime()
            Executors.newVirtualThreadPerTaskExecutor().use { executor ->
                val listFutures = (0 until 8).map {
                    executor.submit {
                        ready.countDown()
                        startGate.await()
                        repeat(5) {
                            val reqStart = System.nanoTime()
                            val response = listProductsRest(category = "ELECTRONICS")
                            val elapsedMs = (System.nanoTime() - reqStart) / 1_000_000.0
                            listLatencies.add(elapsedMs)
                            if (response.statusCode() != 200) errors.incrementAndGet()
                        }
                    }
                }
                val streamFutures = (0 until 8).map {
                    executor.submit {
                        ready.countDown()
                        startGate.await()
                        repeat(5) {
                            val reqStart = System.nanoTime()
                            val items = streamProductsGrpc(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS, 20)
                            val elapsedMs = (System.nanoTime() - reqStart) / 1_000_000.0
                            streamLatencies.add(elapsedMs)
                            if (items.size != 20) errors.incrementAndGet()
                        }
                    }
                }
                val orderFutures = (0 until 8).map { idx ->
                    val targetId = distinctProductIds[idx]
                    executor.submit {
                        ready.countDown()
                        startGate.await()
                        repeat(5) {
                            val reqStart = System.nanoTime()
                            val response = sendPlaceOrderRequest(targetId, 1)
                            val elapsedMs = (System.nanoTime() - reqStart) / 1_000_000.0
                            orderLatencies.add(elapsedMs)
                            if (response.statusCode() != 201) errors.incrementAndGet()
                        }
                    }
                }
                ready.await()
                startGate.countDown()
                (listFutures + streamFutures + orderFutures).forEach { it.get() }
            }
            val wallMs = (System.nanoTime() - wallStart) / 1_000_000.0
            assertEquals(0, errors.get(), "Não deveria haver erros na carga mista rodada $round.")

            val listSorted = listLatencies.sorted()
            val streamSorted = streamLatencies.sorted()
            val orderSorted = orderLatencies.sorted()
            report.appendLine("  R$round: wall=${fmt(wallMs)}ms, erros=${errors.get()}")
            report.appendLine(
                "      ListProducts REST: p50=${fmt(percentile(listSorted, 0.50))}ms, " +
                        "p95=${fmt(percentile(listSorted, 0.95))}ms, p99=${fmt(percentile(listSorted, 0.99))}ms",
            )
            report.appendLine(
                "      StreamProducts gRPC: p50=${fmt(percentile(streamSorted, 0.50))}ms, " +
                        "p95=${fmt(percentile(streamSorted, 0.95))}ms, p99=${fmt(percentile(streamSorted, 0.99))}ms",
            )
            report.appendLine(
                "      PlaceOrder REST->gRPC: p50=${fmt(percentile(orderSorted, 0.50))}ms, " +
                        "p95=${fmt(percentile(orderSorted, 0.95))}ms, p99=${fmt(percentile(orderSorted, 0.99))}ms",
            )
            report.appendLine("      Hikari snapshot: ${readHikariMetricsSnapshot()}")
        }
        report.appendLine()
    }

    private fun <T> auditFlow(label: String, action: () -> T): T {
        val stats = sessionFactory.statistics
        stats.clear()
        val (result, sqls) = sqlRecorder.capture(action)
        report.appendLine("### $label")
        report.appendLine(
            "  SQLs capturados=${sqls.size} | prepareStatementCount=${stats.prepareStatementCount} | " +
                    "queryExecutionCount=${stats.queryExecutionCount} | entityLoadCount=${stats.entityLoadCount} | " +
                    "entityInsertCount=${stats.entityInsertCount} | entityUpdateCount=${stats.entityUpdateCount}",
        )
        sqls.forEachIndexed { idx, sql ->
            val singleLine = sql.replace(Regex("\\s+"), " ").trim()
            report.appendLine("  [${idx + 1}] $singleLine")
        }
        report.appendLine()
        return result
    }

    private fun benchmarkSequential(label: String, block: (Int) -> Unit) {
        repeat(WARMUP_ITERATIONS) { iter ->
            block(iter)
        }

        val roundStats = mutableListOf<LatencyStats>()
        for (round in 1..SEQUENTIAL_ROUNDS) {
            val samplesMs = ArrayList<Double>(SEQUENTIAL_ITERATIONS)
            for (iter in 0 until SEQUENTIAL_ITERATIONS) {
                val startNs = System.nanoTime()
                block(round * 1000 + iter)
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                samplesMs.add(elapsedMs)
            }
            samplesMs.sort()
            roundStats.add(
                LatencyStats(
                    p50 = percentile(samplesMs, 0.50),
                    p95 = percentile(samplesMs, 0.95),
                    p99 = percentile(samplesMs, 0.99),
                    avg = samplesMs.average(),
                ),
            )
        }

        val p50List = roundStats.map { it.p50 }
        val p95List = roundStats.map { it.p95 }
        val p99List = roundStats.map { it.p99 }
        val avgList = roundStats.map { it.avg }

        report.appendLine("### $label")
        roundStats.forEachIndexed { idx, s ->
            report.appendLine(
                "  R${idx + 1}: p50=${fmt(s.p50)}ms | p95=${fmt(s.p95)}ms | p99=${fmt(s.p99)}ms | avg=${fmt(s.avg)}ms",
            )
        }
        report.appendLine(
            "  Resumo (mediana [min..max]): " +
                    "p50=${fmt(median3(p50List))} [${fmt(p50List.min())}..${fmt(p50List.max())}]ms | " +
                    "p95=${fmt(median3(p95List))} [${fmt(p95List.min())}..${fmt(p95List.max())}]ms | " +
                    "p99=${fmt(median3(p99List))} [${fmt(p99List.min())}..${fmt(p99List.max())}]ms | " +
                    "avg=${fmt(median3(avgList))} [${fmt(avgList.min())}..${fmt(avgList.max())}]ms",
        )
        report.appendLine()
    }

    private fun createProductGrpc(sku: String, initialStock: Int = 50) =
        productStub.createProduct(
            CreateProductGrpcRequest.newBuilder()
                .setSku(sku)
                .setName("Produto $sku")
                .setCategory(ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS)
                .setPriceInCents(29_900L)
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

    private fun streamProductsGrpc(category: ProductCategoryProto, maxResults: Int) =
        productStub.streamProducts(
            StreamProductsGrpcRequest.newBuilder()
                .setCategoryFilter(category)
                .setMaxResults(maxResults)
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
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun listProductsRest(category: String?): HttpResponse<String> {
        val query = if (category != null) "category=$category&page=0&size=20" else "page=0&size=20"
        val request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:$serverPort/api/v1/products?$query"))
            .GET()
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun sendPlaceOrderRequest(productId: UUID, quantity: Int): HttpResponse<String> {
        val payload = """{"productId":"$productId","quantity":$quantity}"""
        val request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:$serverPort/api/v1/orders"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun placeOrderRest(productId: UUID, quantity: Int): String {
        val response = sendPlaceOrderRequest(productId, quantity)
        assertEquals(
            201,
            response.statusCode(),
            "Falha ao criar pedido: status=${response.statusCode()} body=${response.body()}"
        )
        return objectMapper.readTree(response.body()).get("id").asString()
    }

    private fun getOrderRest(orderId: String): HttpResponse<String> {
        val request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:$serverPort/api/v1/orders/$orderId"))
            .GET()
            .build()
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun resolveHikariMaximumPoolSize(): Int? {
        if (dataSource is HikariDataSource) {
            return (dataSource as HikariDataSource).maximumPoolSize
        }
        if (dataSource.isWrapperFor(HikariDataSource::class.java)) {
            return dataSource.unwrap(HikariDataSource::class.java).maximumPoolSize
        }
        return null
    }

    private fun readHikariMetricsSnapshot(): String {
        val acquireTimer = meterRegistry.find("hikaricp.connections.acquire").timer()
        val usageTimer = meterRegistry.find("hikaricp.connections.usage").timer()
        val timeoutCounter = meterRegistry.find("hikaricp.connections.timeout").counter()
        val pendingGauge = meterRegistry.find("hikaricp.connections.pending").gauge()
        val activeGauge = meterRegistry.find("hikaricp.connections.active").gauge()

        val acqCount = acquireTimer?.count() ?: -1L
        val acqMean = acquireTimer?.mean(TimeUnit.MILLISECONDS) ?: Double.NaN
        val acqMax = acquireTimer?.max(TimeUnit.MILLISECONDS) ?: Double.NaN
        val useMean = usageTimer?.mean(TimeUnit.MILLISECONDS) ?: Double.NaN
        val useMax = usageTimer?.max(TimeUnit.MILLISECONDS) ?: Double.NaN
        val timeouts = timeoutCounter?.count() ?: -1.0
        val pending = pendingGauge?.value() ?: Double.NaN
        val active = activeGauge?.value() ?: Double.NaN

        return "acquire(count=$acqCount, mean=${fmt(acqMean)}ms, max=${fmt(acqMax)}ms), " +
                "usage(mean=${fmt(useMean)}ms, max=${fmt(useMax)}ms), " +
                "timeouts=${fmt(timeouts)}, pending=${fmt(pending)}, active=${fmt(active)}"
    }

    private fun appendHeader() {
        report.appendLine("================================================================================")
        report.appendLine("RELATÓRIO DE BASELINE DE PERFORMANCE — kotlin-spring-grpc-template")
        report.appendLine("Executado em: ${Instant.now()}")
        report.appendLine("Dataset: $SEED_SIZE produtos (50% ELECTRONICS, 30% BOOKS, 15% HOME, 5% OTHER)")
        report.appendLine("Método de percentis: nearest-rank (ceil(p * N))")
        report.appendLine("================================================================================")
        report.appendLine()
    }

    private fun appendSection(title: String) {
        report.appendLine("--------------------------------------------------------------------------------")
        report.appendLine(title)
        report.appendLine("--------------------------------------------------------------------------------")
        report.appendLine()
    }

    private fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val index = ceil(p * sorted.size).toInt().coerceIn(1, sorted.size) - 1
        return sorted[index]
    }

    private fun median3(values: List<Double>): Double = values.sorted()[1]

    private fun fmt(value: Double): String =
        if (value.isNaN()) "N/A" else String.format(Locale.ROOT, "%.3f", value)

    private data class LatencyStats(
        val p50: Double,
        val p95: Double,
        val p99: Double,
        val avg: Double,
    )

    private companion object {
        private const val SEED_SIZE = 20_000
        private const val BATCH_SIZE = 1_000
        private const val INITIAL_BENCHMARK_STOCK = 10_000
        private const val WARMUP_ITERATIONS = 15
        private const val SEQUENTIAL_ROUNDS = 3
        private const val SEQUENTIAL_ITERATIONS = 50
        private val log = LoggerFactory.getLogger(PerformanceBaselineBenchmarkTest::class.java)
    }
}
