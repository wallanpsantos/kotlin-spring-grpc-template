package com.example.kotlin_spring_grpc_template.product.driven.postgres

import com.example.kotlin_spring_grpc_template.TestcontainersConfiguration
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.DuplicateSkuException
import com.example.kotlin_spring_grpc_template.product.domain.models.Product
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.Money
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductCategory
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductId
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.Sku
import com.example.kotlin_spring_grpc_template.product.driven.postgres.adapters.ProductPostgresAdapter
import com.example.kotlin_spring_grpc_template.product.driven.postgres.repositories.ProductJpaRepository
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageQuery
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Slice de persistência JPA de `ProductPostgresAdapter` contra PostgreSQL 18.4 real (Testcontainers + Flyway).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration::class)
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ProductPostgresAdapterTest {

    @Autowired
    private lateinit var productJpaRepository: ProductJpaRepository

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var transactionTemplate: TransactionTemplate

    private lateinit var adapter: ProductPostgresAdapter

    @BeforeEach
    fun setUp() {
        jdbcTemplate.execute("TRUNCATE TABLE orders, products")
        adapter = ProductPostgresAdapter(productJpaRepository)
    }

    @Test
    fun `deve criar produto no PostgreSQL e restaurar todos os campos ao consultar por id`() {
        val product = Product.create(
            sku = Sku.of("JPA-PROD-01"),
            name = "Monitor 4K IPS",
            category = ProductCategory.ELECTRONICS,
            price = Money(amountInCents = 249_900L, currency = "BRL"),
            initialStock = 14,
            now = Instant.parse("2026-12-13T10:00:00Z"),
        )

        val persisted = transactionTemplate.execute { adapter.create(product) }
        val loaded = adapter.findById(product.id)

        assertNotNull(persisted)
        assertNotNull(loaded)
        assertEquals(product.id, loaded.id)
        assertEquals("JPA-PROD-01", loaded.sku.value)
        assertEquals("Monitor 4K IPS", loaded.name)
        assertEquals(ProductCategory.ELECTRONICS, loaded.category)
        assertEquals(249_900L, loaded.price.amountInCents)
        assertEquals("BRL", loaded.price.currency)
        assertEquals(14, loaded.stockQuantity)
        assertEquals(product.createdAt, loaded.createdAt)
        assertNull(adapter.findById(ProductId(UUID.randomUUID())))
    }

    @Test
    fun `deve traduzir violacao de uk_products_sku para DuplicateSkuException sem mascarar PK duplicada`() {
        val sharedId = ProductId(UUID.randomUUID())
        val first = Product.restore(
            id = sharedId,
            sku = Sku.of("JPA-DUP-01"),
            name = "Produto Original",
            category = ProductCategory.BOOKS,
            price = Money(amountInCents = 8_900L, currency = "BRL"),
            stockQuantity = 5,
            createdAt = Instant.parse("2026-12-13T10:00:00Z"),
        )
        val duplicateSku = Product.create(
            sku = Sku.of("JPA-DUP-01"),
            name = "Produto Duplicado",
            category = ProductCategory.BOOKS,
            price = Money(amountInCents = 9_900L, currency = "BRL"),
            initialStock = 2,
        )
        val duplicatePrimaryKey = Product.restore(
            id = sharedId,
            sku = Sku.of("JPA-OUTRO-SKU-02"),
            name = "Produto Outra Chave",
            category = ProductCategory.BOOKS,
            price = Money(amountInCents = 9_900L, currency = "BRL"),
            stockQuantity = 2,
            createdAt = Instant.parse("2026-12-13T10:00:00Z"),
        )

        transactionTemplate.execute { adapter.create(first) }

        assertThrows<DuplicateSkuException> {
            transactionTemplate.execute { adapter.create(duplicateSku) }
        }
        assertThrows<DataIntegrityViolationException> {
            transactionTemplate.execute { adapter.create(duplicatePrimaryKey) }
        }
    }

    @Test
    fun `deve paginar produtos ordenados deterministicamente por createdAt e id com e sem filtro de categoria`() {
        val sameInstant = Instant.parse("2026-12-13T10:00:00Z")
        val laterInstant = Instant.parse("2026-12-13T10:01:00Z")

        val higherIdAtTie = Product.restore(
            id = ProductId(UUID.fromString("00000000-0000-0000-0000-000000000020")),
            sku = Sku.of("ORD-ELE-B"),
            name = "Eletrônico B",
            category = ProductCategory.ELECTRONICS,
            price = Money(amountInCents = 20_000L, currency = "BRL"),
            stockQuantity = 10,
            createdAt = sameInstant,
        )
        val lowerIdAtTie = Product.restore(
            id = ProductId(UUID.fromString("00000000-0000-0000-0000-000000000010")),
            sku = Sku.of("ORD-ELE-A"),
            name = "Eletrônico A",
            category = ProductCategory.ELECTRONICS,
            price = Money(amountInCents = 10_000L, currency = "BRL"),
            stockQuantity = 10,
            createdAt = sameInstant,
        )
        val laterBook = Product.restore(
            id = ProductId(UUID.fromString("00000000-0000-0000-0000-000000000001")),
            sku = Sku.of("ORD-BOK-C"),
            name = "Livro C",
            category = ProductCategory.BOOKS,
            price = Money(amountInCents = 5_000L, currency = "BRL"),
            stockQuantity = 10,
            createdAt = laterInstant,
        )

        // Insere fora de ordem para comprovar que o índice composto ordena por (created_at ASC, id ASC).
        transactionTemplate.execute {
            adapter.create(laterBook)
            adapter.create(higherIdAtTie)
            adapter.create(lowerIdAtTie)
        }

        val firstPageAll = adapter.findAll(category = null, pageQuery = PageQuery(page = 0, size = 2))
        val secondPageAll = adapter.findAll(category = null, pageQuery = PageQuery(page = 1, size = 2))
        val emptyPageBeyondTotal = adapter.findAll(category = null, pageQuery = PageQuery(page = 5, size = 2))
        val onlyElectronics = adapter.findAll(
            category = ProductCategory.ELECTRONICS,
            pageQuery = PageQuery(page = 0, size = 10),
        )

        assertEquals(listOf("ORD-ELE-A", "ORD-ELE-B"), firstPageAll.items.map { it.sku.value })
        assertEquals(3L, firstPageAll.totalElements)
        assertEquals(2, firstPageAll.totalPages)
        assertEquals(listOf("ORD-BOK-C"), secondPageAll.items.map { it.sku.value })
        assertTrue(emptyPageBeyondTotal.items.isEmpty())
        assertEquals(listOf("ORD-ELE-A", "ORD-ELE-B"), onlyElectronics.items.map { it.sku.value })
        assertEquals(2L, onlyElectronics.totalElements)
    }

    @Test
    fun `deve retornar fatia limitada em findSlice respeitando categoria e ordenacao deterministica mesmo fora de ordem`() {
        val tieInstant = Instant.parse("2026-12-13T12:00:00Z")
        val laterInstant = tieInstant.plusSeconds(10)

        val itemTieHighId = Product.restore(
            id = ProductId(UUID.fromString("00000000-0000-0000-0000-000000000030")),
            sku = Sku.of("SLC-TIE-B"),
            name = "Item Tie B",
            category = ProductCategory.ELECTRONICS,
            price = Money(1_000L),
            stockQuantity = 5,
            createdAt = tieInstant,
        )
        val itemTieLowId = Product.restore(
            id = ProductId(UUID.fromString("00000000-0000-0000-0000-000000000010")),
            sku = Sku.of("SLC-TIE-A"),
            name = "Item Tie A",
            category = ProductCategory.ELECTRONICS,
            price = Money(1_000L),
            stockQuantity = 5,
            createdAt = tieInstant,
        )
        val middleBook = Product.restore(
            id = ProductId(UUID.fromString("00000000-0000-0000-0000-000000000005")),
            sku = Sku.of("SLC-BOK-1"),
            name = "Livro 1",
            category = ProductCategory.BOOKS,
            price = Money(1_000L),
            stockQuantity = 5,
            createdAt = tieInstant.plusSeconds(5),
        )
        val latestElectronics = Product.restore(
            id = ProductId(UUID.fromString("00000000-0000-0000-0000-000000000001")),
            sku = Sku.of("SLC-LATE-C"),
            name = "Item Tardio",
            category = ProductCategory.ELECTRONICS,
            price = Money(1_000L),
            stockQuantity = 5,
            createdAt = laterInstant,
        )

        // Insere em ordem inversa para impedir dependência da ordem física do heap PostgreSQL.
        transactionTemplate.execute {
            adapter.create(latestElectronics)
            adapter.create(middleBook)
            adapter.create(itemTieHighId)
            adapter.create(itemTieLowId)
        }

        val sliceAll = adapter.findSlice(category = null, limit = 3)
        val sliceElectronics = adapter.findSlice(category = ProductCategory.ELECTRONICS, limit = 3)

        assertEquals(listOf("SLC-TIE-A", "SLC-TIE-B", "SLC-BOK-1"), sliceAll.map { it.sku.value })
        assertEquals(listOf("SLC-TIE-A", "SLC-TIE-B", "SLC-LATE-C"), sliceElectronics.map { it.sku.value })
    }

    @Test
    fun `deve reservar estoque atomicamente incrementando version e validar quantidade e insuficiencia`() {
        val product = Product.create(
            sku = Sku.of("RES-JPA-01"),
            name = "Teclado Compacto",
            category = ProductCategory.ELECTRONICS,
            price = Money(amountInCents = 35_000L, currency = "BRL"),
            initialStock = 5,
        )
        transactionTemplate.execute { adapter.create(product) }

        val partial = transactionTemplate.execute { adapter.reserveStock(product.id, 3) }
        val exactExhaust = transactionTemplate.execute { adapter.reserveStock(product.id, 2) }
        val rejected = transactionTemplate.execute { adapter.reserveStock(product.id, 1) }
        val missing = transactionTemplate.execute { adapter.reserveStock(ProductId(UUID.randomUUID()), 1) }
        val reloaded = adapter.findById(product.id)

        assertNotNull(partial)
        assertEquals(2, partial.stockQuantity)
        assertNotNull(exactExhaust)
        assertEquals(0, exactExhaust.stockQuantity)
        assertNull(rejected)
        assertNull(missing)
        assertNotNull(reloaded)
        assertEquals(0, reloaded.stockQuantity)

        val dbVersion = jdbcTemplate.queryForObject(
            "SELECT version FROM products WHERE id = ?",
            Long::class.java,
            product.id.value,
        )
        assertEquals(2L, dbVersion)

        assertThrows<IllegalArgumentException> { adapter.reserveStock(product.id, 0) }
        assertThrows<IllegalArgumentException> { adapter.reserveStock(product.id, -5) }
    }

    @Test
    fun `deve impedir overselling sob concorrencia real no limite do estoque`() {
        val product = Product.create(
            sku = Sku.of("RES-RACE-01"),
            name = "Placa de Vídeo Limite",
            category = ProductCategory.ELECTRONICS,
            price = Money(amountInCents = 300_000L, currency = "BRL"),
            initialStock = 5,
        )
        transactionTemplate.execute { adapter.create(product) }

        val threadCount = 16
        val ready = CountDownLatch(threadCount)
        val startGate = CountDownLatch(1)
        val outcomes = CopyOnWriteArrayList<Product?>()

        Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            val futures = (0 until threadCount).map {
                executor.submit {
                    ready.countDown()
                    assertTrue(startGate.await(10, TimeUnit.SECONDS))
                    val result = transactionTemplate.execute { adapter.reserveStock(product.id, 1) }
                    outcomes.add(result)
                }
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS))
            startGate.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
        }

        assertEquals(5, outcomes.count { it != null })
        assertEquals(11, outcomes.count { it == null })

        val finalStock = jdbcTemplate.queryForObject(
            "SELECT stock_quantity FROM products WHERE id = ?",
            Int::class.java,
            product.id.value,
        )
        val finalVersion = jdbcTemplate.queryForObject(
            "SELECT version FROM products WHERE id = ?",
            Long::class.java,
            product.id.value,
        )
        assertEquals(0, finalStock)
        assertEquals(5L, finalVersion)
    }
}
