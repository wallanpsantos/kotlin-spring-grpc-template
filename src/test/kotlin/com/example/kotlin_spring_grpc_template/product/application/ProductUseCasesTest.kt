package com.example.kotlin_spring_grpc_template.product.application

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.CreateProductCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.ReserveStockCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.GetProductQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.ListProductsQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.StreamProductsQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.out.repository.ProductRepositoryPort
import com.example.kotlin_spring_grpc_template.product.application.usecases.CreateProductUseCase
import com.example.kotlin_spring_grpc_template.product.application.usecases.GetProductUseCase
import com.example.kotlin_spring_grpc_template.product.application.usecases.ListProductsUseCase
import com.example.kotlin_spring_grpc_template.product.application.usecases.ReserveStockUseCase
import com.example.kotlin_spring_grpc_template.product.application.usecases.StreamProductsUseCase
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.DuplicateSkuException
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.InsufficientStockException
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.InvalidProductCategoryException
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.ProductNotFoundException
import com.example.kotlin_spring_grpc_template.product.domain.models.Product
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductCategory
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductId
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageQuery
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageResult
import com.example.kotlin_spring_grpc_template.shared.application.ports.out.TransactionPort
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.UUID
import kotlin.math.ceil
import kotlin.test.assertEquals

class ProductUseCasesTest {

    private lateinit var repository: FakeProductRepository
    private lateinit var transactionPort: FakeTransactionPort
    private lateinit var createProductUseCase: CreateProductUseCase
    private lateinit var getProductUseCase: GetProductUseCase
    private lateinit var listProductsUseCase: ListProductsUseCase
    private lateinit var streamProductsUseCase: StreamProductsUseCase
    private lateinit var reserveStockUseCase: ReserveStockUseCase

    @BeforeEach
    fun setUp() {
        repository = FakeProductRepository()
        transactionPort = FakeTransactionPort()
        createProductUseCase = CreateProductUseCase(repository, transactionPort)
        getProductUseCase = GetProductUseCase(repository)
        listProductsUseCase = ListProductsUseCase(repository)
        streamProductsUseCase = StreamProductsUseCase(repository)
        reserveStockUseCase = ReserveStockUseCase(repository, transactionPort)
    }

    @Test
    fun `deve criar e consultar produto com sucesso`() {
        val created = createProductUseCase.execute(
            CreateProductCommand(
                sku = "TEC-MEC-01",
                name = "Teclado Mecânico",
                category = "ELECTRONICS",
                priceInCents = 49_900,
                currency = " usd ",
                initialStock = 15,
            ),
        )

        val fetched = getProductUseCase.execute(GetProductQuery(created.id))

        assertEquals(created.id, fetched.id)
        assertEquals("TEC-MEC-01", fetched.sku)
        assertEquals("USD", fetched.currency)
        assertEquals(15, fetched.stockQuantity)
        assertEquals(1, transactionPort.executions)
    }

    @Test
    fun `nao deve iniciar transacao quando criacao ou reserva falhar em validacao de entrada`() {
        assertThrows<InvalidProductCategoryException> {
            createProductUseCase.execute(
                CreateProductCommand("BAD-CAT", "Produto", "UNKNOWN", 10_000, "BRL", 1),
            )
        }
        assertThrows<IllegalArgumentException> {
            reserveStockUseCase.execute(ReserveStockCommand(UUID.randomUUID(), 0))
        }
        assertThrows<IllegalArgumentException> {
            reserveStockUseCase.execute(ReserveStockCommand(UUID.randomUUID(), Product.MAX_RESERVATION_QUANTITY + 1))
        }
        assertEquals(0, transactionPort.executions)
    }

    @Test
    fun `deve rejeitar criacao de produto com sku duplicado`() {
        val command = CreateProductCommand(
            sku = "SKU-DUP-01",
            name = "Monitor 4K",
            category = "ELECTRONICS",
            priceInCents = 210_000,
            currency = "BRL",
            initialStock = 4,
        )
        createProductUseCase.execute(command)

        assertThrows<DuplicateSkuException> {
            createProductUseCase.execute(command)
        }
    }

    @Test
    fun `deve lancar ProductNotFoundException ao buscar id inexistente`() {
        assertThrows<ProductNotFoundException> {
            getProductUseCase.execute(GetProductQuery(UUID.randomUUID()))
        }
    }

    @Test
    fun `deve reservar estoque e atualizar saldo persistido`() {
        val created = createProductUseCase.execute(
            CreateProductCommand(
                sku = "SSD-NVME-1TB",
                name = "SSD NVMe 1TB",
                category = "ELECTRONICS",
                priceInCents = 55_000,
                currency = "BRL",
                initialStock = 8,
            ),
        )

        val reserved = reserveStockUseCase.execute(ReserveStockCommand(created.id, 3))

        assertEquals(5, reserved.stockQuantity)
        assertEquals(5, getProductUseCase.execute(GetProductQuery(created.id)).stockQuantity)
        assertEquals(2, transactionPort.executions)
    }

    @Test
    fun `deve falhar ao reservar estoque insuficiente ou de produto inexistente`() {
        val created = createProductUseCase.execute(
            CreateProductCommand(
                sku = "LIVRO-DDD",
                name = "Domain-Driven Design",
                category = "BOOKS",
                priceInCents = 14_500,
                currency = "BRL",
                initialStock = 1,
            ),
        )

        assertThrows<InsufficientStockException> {
            reserveStockUseCase.execute(ReserveStockCommand(created.id, 2))
        }
        assertThrows<ProductNotFoundException> {
            reserveStockUseCase.execute(ReserveStockCommand(UUID.randomUUID(), 1))
        }
        assertThrows<IllegalArgumentException> {
            reserveStockUseCase.execute(ReserveStockCommand(created.id, 0))
        }
        assertThrows<IllegalArgumentException> {
            reserveStockUseCase.execute(ReserveStockCommand(created.id, -1))
        }
    }

    @Test
    fun `deve listar produtos paginados filtrando por categoria`() {
        createProductUseCase.execute(
            CreateProductCommand("ELE-001", "Fone Bluetooth", "ELECTRONICS", 30_000, "BRL", 10),
        )
        createProductUseCase.execute(
            CreateProductCommand("ELE-002", "Webcam Full HD", "ELECTRONICS", 25_000, "BRL", 6),
        )
        createProductUseCase.execute(
            CreateProductCommand("BOK-001", "Clean Architecture", "BOOKS", 9_900, "BRL", 20),
        )

        val page = listProductsUseCase.execute(
            ListProductsQuery(
                category = "ELECTRONICS",
                pageQuery = PageQuery(page = 0, size = 10),
            ),
        )

        assertEquals(2, page.items.size)
        assertEquals(2L, page.totalElements)
        assertEquals(setOf("ELE-001", "ELE-002"), page.items.map { it.sku }.toSet())

        val allSecondPage = listProductsUseCase.execute(
            ListProductsQuery(
                category = "   ",
                pageQuery = PageQuery(page = 1, size = 2),
            ),
        )
        assertEquals(1, allSecondPage.items.size)
        assertEquals(3L, allSecondPage.totalElements)
        assertEquals(2, allSecondPage.totalPages)

        assertThrows<InvalidProductCategoryException> {
            listProductsUseCase.execute(ListProductsQuery(category = "INVALID"))
        }
    }

    @Test
    fun `deve transmitir produtos para stream respeitando categoria e limite maximo`() {
        createProductUseCase.execute(
            CreateProductCommand("STR-ELE-01", "Fone Bluetooth", "ELECTRONICS", 30_000, "BRL", 10),
        )
        createProductUseCase.execute(
            CreateProductCommand("STR-ELE-02", "Webcam Full HD", "ELECTRONICS", 25_000, "BRL", 6),
        )
        createProductUseCase.execute(
            CreateProductCommand("STR-BOK-01", "Clean Architecture", "BOOKS", 9_900, "BRL", 20),
        )

        val limitedAll = streamProductsUseCase.execute(StreamProductsQuery(category = "   ", maxResults = 2))
        val onlyElectronics = streamProductsUseCase.execute(
            StreamProductsQuery(category = "ELECTRONICS", maxResults = 1),
        )

        assertEquals(2, limitedAll.size)
        assertEquals(1, onlyElectronics.size)
        assertEquals("ELECTRONICS", onlyElectronics.single().category)
        assertThrows<InvalidProductCategoryException> {
            streamProductsUseCase.execute(StreamProductsQuery(category = "INVALID", maxResults = 5))
        }
    }

    private class FakeTransactionPort : TransactionPort {
        var executions: Int = 0
            private set

        override fun <T> execute(action: () -> T): T {
            executions++
            return action()
        }
    }

    private class FakeProductRepository : ProductRepositoryPort {
        private val store = linkedMapOf<UUID, Product>()

        override fun create(product: Product): Product {
            if (store.values.any { it.sku == product.sku }) {
                throw DuplicateSkuException(product.sku.value)
            }
            store[product.id.value] = product
            return product
        }

        override fun reserveStock(id: ProductId, quantity: Int): Product? {
            val current = store[id.value] ?: return null
            if (quantity > current.stockQuantity) {
                return null
            }
            val updated = current.reserveStock(quantity)
            store[id.value] = updated
            return updated
        }

        override fun findById(id: ProductId): Product? = store[id.value]

        override fun findAll(category: ProductCategory?, pageQuery: PageQuery): PageResult<Product> {
            val filtered = store.values
                .filter { category == null || it.category == category }
                .sortedWith(compareBy<Product>({ it.createdAt }, { it.id.value }))
            val fromIndex = (pageQuery.page.toLong() * pageQuery.size).coerceAtMost(filtered.size.toLong()).toInt()
            val toIndex = (fromIndex.toLong() + pageQuery.size).coerceAtMost(filtered.size.toLong()).toInt()
            val totalPages = if (filtered.isEmpty()) 0 else ceil(filtered.size.toDouble() / pageQuery.size).toInt()
            return PageResult(
                items = filtered.subList(fromIndex, toIndex),
                page = pageQuery.page,
                size = pageQuery.size,
                totalElements = filtered.size.toLong(),
                totalPages = totalPages,
            )
        }

        override fun findSlice(category: ProductCategory?, limit: Int): List<Product> =
            store.values
                .filter { category == null || it.category == category }
                .sortedWith(compareBy<Product>({ it.createdAt }, { it.id.value }))
                .take(limit)
    }
}
