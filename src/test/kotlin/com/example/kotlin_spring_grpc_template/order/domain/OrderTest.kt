package com.example.kotlin_spring_grpc_template.order.domain

import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderAmountOverflowException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderCatalogProductNotFoundException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderInsufficientStockException
import com.example.kotlin_spring_grpc_template.order.domain.models.Order
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.CatalogProductSnapshot
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderId
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderMoney
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderStatus
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OrderTest {

    @Test
    fun `deve criar pedido calculando valor total multiplicando preco unitario pela quantidade`() {
        val snapshot = CatalogProductSnapshot(
            productId = UUID.randomUUID(),
            sku = "NB-GRPC-01",
            name = "Notebook Dev",
            unitPrice = OrderMoney(amountInCents = 250_000, currency = "BRL"),
        )

        val order = Order.place(snapshot = snapshot, quantity = 3)

        assertEquals(snapshot.productId, order.productId)
        assertEquals("NB-GRPC-01", order.productSku)
        assertEquals(3, order.quantity)
        assertEquals(250_000L, order.unitPrice.amountInCents)
        assertEquals(750_000L, order.totalPrice.amountInCents)
        assertEquals(OrderStatus.CONFIRMED, order.status)
    }

    @Test
    fun `deve rejeitar pedido com quantidade fora dos limites permitidos`() {
        val snapshot = CatalogProductSnapshot(
            productId = UUID.randomUUID(),
            sku = "LIVRO-01",
            name = "Livro",
            unitPrice = OrderMoney(amountInCents = 10_000, currency = "BRL"),
        )

        assertThrows<IllegalArgumentException> { Order.place(snapshot = snapshot, quantity = 0) }
        assertThrows<IllegalArgumentException> { Order.place(snapshot = snapshot, quantity = -1) }
        assertThrows<IllegalArgumentException> {
            Order.place(snapshot = snapshot, quantity = Order.MAX_ORDER_QUANTITY + 1)
        }
    }

    @Test
    fun `deve validar OrderMoney e traduzir overflow aritmetico para OrderAmountOverflowException`() {
        assertThrows<IllegalArgumentException> { OrderMoney(amountInCents = -1L, currency = "BRL") }
        listOf("", "BR", "REAL", "brl", "123", "   ", "\u0000\u0000\u0000").forEach { invalid ->
            assertThrows<IllegalArgumentException> { OrderMoney(amountInCents = 1_000L, currency = invalid) }
        }

        val money = OrderMoney(amountInCents = 1_000L, currency = "USD")
        assertThrows<IllegalArgumentException> { money * 0 }
        assertThrows<IllegalArgumentException> { money * -2 }

        val overflowEx = assertThrows<OrderAmountOverflowException> {
            OrderMoney(amountInCents = Long.MAX_VALUE, currency = "BRL") * 2
        }
        assertEquals("ORDER_AMOUNT_OVERFLOW", overflowEx.code)
        assertEquals(ErrorCategory.BUSINESS_RULE, overflowEx.category)
    }

    @Test
    fun `deve validar limites e caracteres de controle em CatalogProductSnapshot e Order restore`() {
        val productId = UUID.randomUUID()
        val unitPrice = OrderMoney(amountInCents = 1_000L, currency = "BRL")

        assertThrows<IllegalArgumentException> {
            CatalogProductSnapshot(productId, "   ", "Nome", unitPrice)
        }
        assertThrows<IllegalArgumentException> {
            CatalogProductSnapshot(productId, "S".repeat(65), "Nome", unitPrice)
        }
        assertThrows<IllegalArgumentException> {
            CatalogProductSnapshot(productId, "SKU\n1", "Nome", unitPrice)
        }
        assertThrows<IllegalArgumentException> {
            CatalogProductSnapshot(productId, "SKU-01", "   ", unitPrice)
        }
        assertThrows<IllegalArgumentException> {
            CatalogProductSnapshot(productId, "SKU-01", "N".repeat(161), unitPrice)
        }
        assertThrows<IllegalArgumentException> {
            CatalogProductSnapshot(productId, "SKU-01", "Nome\u0000", unitPrice)
        }

        val now = Instant.parse("2026-12-13T10:00:00Z")
        assertThrows<IllegalArgumentException> {
            Order.restore(
                id = OrderId.generate(),
                productId = productId,
                productSku = "",
                productName = "Produto",
                quantity = 1,
                unitPrice = unitPrice,
                totalPrice = unitPrice,
                status = OrderStatus.CONFIRMED,
                createdAt = now,
            )
        }
        assertThrows<IllegalArgumentException> {
            Order.restore(
                id = OrderId.generate(),
                productId = productId,
                productSku = "SKU-01",
                productName = "Produto",
                quantity = 1,
                unitPrice = unitPrice,
                totalPrice = OrderMoney(amountInCents = 1_000L, currency = "USD"),
                status = OrderStatus.CONFIRMED,
                createdAt = now,
            )
        }
    }

    @Test
    fun `deve usar mensagens fallback quando detail remoto for nulo ou em branco`() {
        val productId = UUID.randomUUID()

        val notFoundNull = OrderCatalogProductNotFoundException(productId, null)
        val notFoundBlank = OrderCatalogProductNotFoundException(productId, "   ")
        assertTrue(notFoundNull.message.contains(productId.toString()))
        assertTrue(notFoundBlank.message.contains(productId.toString()))

        val stockNull = OrderInsufficientStockException(productId, null)
        val stockBlank = OrderInsufficientStockException(productId, "  ")
        assertTrue(stockNull.message.contains(productId.toString()))
        assertTrue(stockBlank.message.contains(productId.toString()))
    }
}
