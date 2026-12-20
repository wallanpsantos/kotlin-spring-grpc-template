package com.example.kotlin_spring_grpc_template.product.domain

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.StreamProductsQuery
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.InsufficientStockException
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.InvalidProductCategoryException
import com.example.kotlin_spring_grpc_template.product.domain.models.Product
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.Money
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductCategory
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductId
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.Sku
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageQuery
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageResult
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ProductTest {

    @Test
    fun `deve criar produto valido normalizando sku e moeda`() {
        val product = Product.create(
            sku = Sku.of("  nb-pro-15  "),
            name = "  Notebook Pro 15  ",
            category = ProductCategory.ELECTRONICS,
            price = Money(amountInCents = 750_000, currency = "BRL"),
            initialStock = 10,
        )

        assertNotNull(product.id.value)
        assertEquals("NB-PRO-15", product.sku.value)
        assertEquals("Notebook Pro 15", product.name)
        assertEquals(ProductCategory.ELECTRONICS, product.category)
        assertEquals(750_000L, product.price.amountInCents)
        assertEquals(10, product.stockQuantity)
    }

    @Test
    fun `deve aceitar e rejeitar limites de tamanho e caracteres do sku`() {
        assertEquals("ABC", Sku.of("abc").value)
        val maxSku = "A".repeat(64)
        assertEquals(maxSku, Sku.of(maxSku).value)

        assertThrows<IllegalArgumentException> { Sku.of("") }
        assertThrows<IllegalArgumentException> { Sku.of("   ") }
        assertThrows<IllegalArgumentException> { Sku.of("ab") }
        assertThrows<IllegalArgumentException> { Sku.of("sku com espaco") }
        assertThrows<IllegalArgumentException> { Sku.of("AB_1") }
        assertThrows<IllegalArgumentException> { Sku("abc") }
        assertThrows<IllegalArgumentException> { Sku.of("A".repeat(65)) }
        val oversizedEx = assertThrows<IllegalArgumentException> { Sku.of("X".repeat(200)) }
        assertFalse(oversizedEx.message.orEmpty().contains("XXXX"))
    }

    @Test
    fun `deve validar limites monetarios e exigir moeda ISO-4217 ASCII de 3 letras maiusculas`() {
        assertEquals(0L, Money(amountInCents = 0L, currency = "USD").amountInCents)
        assertEquals(
            Money.MAX_AMOUNT_IN_CENTS,
            Money(amountInCents = Money.MAX_AMOUNT_IN_CENTS, currency = "BRL").amountInCents,
        )

        assertThrows<IllegalArgumentException> { Money(amountInCents = -1, currency = "BRL") }
        assertThrows<IllegalArgumentException> {
            Money(amountInCents = Money.MAX_AMOUNT_IN_CENTS + 1, currency = "BRL")
        }
        listOf("", "BR", "REAL", "brl", "123", "   ", "\u0000\u0000\u0000", "A-B").forEach { invalid ->
            assertThrows<IllegalArgumentException> { Money(amountInCents = 1_000L, currency = invalid) }
        }
    }

    @Test
    fun `deve normalizar e validar todas as categorias sanitizando entrada invalida`() {
        assertEquals(ProductCategory.ELECTRONICS, ProductCategory.fromRaw("electronics"))
        assertEquals(ProductCategory.BOOKS, ProductCategory.fromRaw("  books  "))
        assertEquals(ProductCategory.HOME, ProductCategory.fromRaw("HOME"))
        assertEquals(ProductCategory.OTHER, ProductCategory.fromRaw("Other"))

        val simpleEx = assertThrows<InvalidProductCategoryException> {
            ProductCategory.fromRaw("INVALID_CATEGORY")
        }
        assertEquals("INVALID_PRODUCT_CATEGORY", simpleEx.code)
        assertEquals(ErrorCategory.VALIDATION, simpleEx.category)

        val forgedAndLong = "GAMES\r\nFAKE_LOG_" + "X".repeat(120)
        val sanitizedEx = assertThrows<InvalidProductCategoryException> {
            ProductCategory.fromRaw(forgedAndLong)
        }
        assertFalse(sanitizedEx.message.contains("\r"))
        assertFalse(sanitizedEx.message.contains("\n"))
        assertTrue(sanitizedEx.message.contains("..."))
        assertTrue(sanitizedEx.message.length < 150)
    }

    @Test
    fun `deve validar invariantes de nome e estoque na criacao e restauracao do produto`() {
        val exact160 = "P".repeat(160)
        val zeroStock = Product.create(
            sku = Sku.of("ZERO-01"),
            name = exact160,
            category = ProductCategory.OTHER,
            price = Money(0L),
            initialStock = 0,
        )
        assertEquals(0, zeroStock.stockQuantity)
        assertEquals(160, zeroStock.name.length)

        assertThrows<IllegalArgumentException> {
            Product.create(Sku.of("BAD-01"), "   ", ProductCategory.HOME, Money(1_000L), 1)
        }
        assertThrows<IllegalArgumentException> {
            Product.create(Sku.of("BAD-02"), "P".repeat(161), ProductCategory.HOME, Money(1_000L), 1)
        }
        assertThrows<IllegalArgumentException> {
            Product.create(Sku.of("BAD-03"), "Nome\u0000Nul", ProductCategory.HOME, Money(1_000L), 1)
        }
        assertThrows<IllegalArgumentException> {
            Product.create(Sku.of("BAD-04"), "Nome\nBreak", ProductCategory.HOME, Money(1_000L), 1)
        }
        assertThrows<IllegalArgumentException> {
            Product.create(Sku.of("BAD-05"), "Nome", ProductCategory.HOME, Money(1_000L), -1)
        }
        assertThrows<IllegalArgumentException> {
            Product.restore(
                id = ProductId(UUID.randomUUID()),
                sku = Sku.of("BAD-06"),
                name = "",
                category = ProductCategory.HOME,
                price = Money(1_000L),
                stockQuantity = 1,
                createdAt = Instant.now(),
            )
        }
    }

    @Test
    fun `deve reservar estoque ate zerar preservando imutabilidade do agregado original`() {
        val product = Product.create(
            sku = Sku.of("LIVRO-GRPC-01"),
            name = "gRPC na Prática",
            category = ProductCategory.BOOKS,
            price = Money(amountInCents = 12_900),
            initialStock = 5,
        )

        val partial = product.reserveStock(2)
        val exhausted = partial.reserveStock(3)

        assertEquals(5, product.stockQuantity)
        assertEquals(3, partial.stockQuantity)
        assertEquals(0, exhausted.stockQuantity)
        assertEquals(product.id, exhausted.id)
    }

    @Test
    fun `deve lancar InsufficientStockException com codigo e categoria quando quantidade exceder estoque`() {
        val product = Product.create(
            sku = Sku.of("CAF-001"),
            name = "Cafeteira Expressa",
            category = ProductCategory.HOME,
            price = Money(amountInCents = 45_000),
            initialStock = 2,
        )

        val exception = assertThrows<InsufficientStockException> {
            product.reserveStock(3)
        }
        assertEquals("INSUFFICIENT_STOCK", exception.code)
        assertEquals(ErrorCategory.BUSINESS_RULE, exception.category)
        assertTrue(exception.message.contains("solicitado=3"))
        assertTrue(exception.message.contains("disponível=2"))
    }

    @Test
    fun `deve rejeitar reserva com quantidade menor ou igual a zero ou acima do teto`() {
        val product = Product.create(
            sku = Sku.of("MOUSE-01"),
            name = "Mouse Sem Fio",
            category = ProductCategory.ELECTRONICS,
            price = Money(amountInCents = 19_900),
            initialStock = 5,
        )

        assertThrows<IllegalArgumentException> { product.reserveStock(0) }
        assertThrows<IllegalArgumentException> { product.reserveStock(-2) }
        assertThrows<IllegalArgumentException> {
            product.reserveStock(Product.MAX_RESERVATION_QUANTITY + 1)
        }
    }

    @Test
    fun `deve validar limites de PageQuery, StreamProductsQuery e transformacao PageResult map`() {
        val validPage = PageQuery(page = 1_000, size = 100)
        assertEquals(1_000, validPage.page)
        assertEquals(100, validPage.size)

        assertThrows<IllegalArgumentException> { PageQuery(page = -1, size = 20) }
        assertThrows<IllegalArgumentException> { PageQuery(page = PageQuery.MAX_PAGE + 1, size = 1) }
        assertThrows<IllegalArgumentException> { PageQuery(page = 0, size = 0) }
        assertThrows<IllegalArgumentException> { PageQuery(page = 0, size = PageQuery.MAX_SIZE + 1) }
        assertThrows<IllegalArgumentException> { PageQuery(page = 2_000, size = 100) }
        assertThrows<IllegalArgumentException> { PageQuery(page = 50_000_000, size = 100) }

        val mapped = PageResult(
            items = listOf(1, 2, 3),
            page = 1,
            size = 3,
            totalElements = 9L,
            totalPages = 3,
        ).map { it.toString() }
        assertEquals(listOf("1", "2", "3"), mapped.items)
        assertEquals(1, mapped.page)
        assertEquals(3, mapped.size)
        assertEquals(9L, mapped.totalElements)
        assertEquals(3, mapped.totalPages)

        assertEquals(1, StreamProductsQuery(maxResults = 1).maxResults)
        assertEquals(100, StreamProductsQuery(maxResults = 100).maxResults)
        assertThrows<IllegalArgumentException> { StreamProductsQuery(maxResults = 0) }
        assertThrows<IllegalArgumentException> { StreamProductsQuery(maxResults = 101) }
    }
}
