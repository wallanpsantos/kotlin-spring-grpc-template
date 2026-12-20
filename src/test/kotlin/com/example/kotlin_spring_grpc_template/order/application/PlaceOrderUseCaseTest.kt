package com.example.kotlin_spring_grpc_template.order.application

import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.commands.PlaceOrderCommand
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.queries.GetOrderQuery
import com.example.kotlin_spring_grpc_template.order.application.ports.out.integration.ProductCatalogPort
import com.example.kotlin_spring_grpc_template.order.application.ports.out.repository.OrderRepositoryPort
import com.example.kotlin_spring_grpc_template.order.application.usecases.GetOrderUseCase
import com.example.kotlin_spring_grpc_template.order.application.usecases.PlaceOrderUseCase
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.CatalogServiceUnavailableException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderCatalogProductNotFoundException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderInsufficientStockException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderNotFoundException
import com.example.kotlin_spring_grpc_template.order.domain.models.Order
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.CatalogProductSnapshot
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderId
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderMoney
import com.example.kotlin_spring_grpc_template.shared.application.ports.out.TransactionPort
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaceOrderUseCaseTest {

    private lateinit var orderRepository: FakeOrderRepository
    private lateinit var transactionPort: FakeTransactionPort

    @BeforeEach
    fun setUp() {
        orderRepository = FakeOrderRepository()
        transactionPort = FakeTransactionPort()
    }

    @Test
    fun `deve executar chamada gRPC fora da transacao e persistir pedido dentro de uma unica transacao`() {
        val productId = UUID.randomUUID()
        var catalogExecutedOutsideTransaction = false
        val catalogPort = ProductCatalogPort { id, _ ->
            assertFalse(transactionPort.inTransaction, "Chamada gRPC não deve ocorrer dentro de TransactionPort.")
            catalogExecutedOutsideTransaction = true
            CatalogProductSnapshot(
                productId = id,
                sku = "HEADSET-01",
                name = "Headset Studio",
                unitPrice = OrderMoney(amountInCents = 35_000, currency = "BRL"),
            )
        }
        val placeOrderUseCase = PlaceOrderUseCase(catalogPort, orderRepository, transactionPort)
        val getOrderUseCase = GetOrderUseCase(orderRepository)

        val created = placeOrderUseCase.execute(PlaceOrderCommand(productId = productId, quantity = 2))
        val fetched = getOrderUseCase.execute(GetOrderQuery(created.id))

        assertTrue(catalogExecutedOutsideTransaction)
        assertEquals(1, transactionPort.executions)
        assertTrue(orderRepository.savedInsideTransaction)
        assertEquals(created.id, fetched.id)
        assertEquals(70_000L, fetched.totalPriceInCents)
        assertEquals("CONFIRMED", fetched.status)
        assertEquals(1, orderRepository.count())
    }

    @Test
    fun `deve rejeitar quantidade invalida antes de acionar catalogo via gRPC ou transacao`() {
        var catalogCalled = false
        val catalogPort = ProductCatalogPort { _, _ ->
            catalogCalled = true
            error("Não deveria acionar o catálogo quando quantity é inválida.")
        }
        val placeOrderUseCase = PlaceOrderUseCase(catalogPort, orderRepository, transactionPort)
        val productId = UUID.randomUUID()

        assertThrows<IllegalArgumentException> {
            placeOrderUseCase.execute(PlaceOrderCommand(productId = productId, quantity = 0))
        }
        assertThrows<IllegalArgumentException> {
            placeOrderUseCase.execute(PlaceOrderCommand(productId = productId, quantity = -1))
        }
        assertThrows<IllegalArgumentException> {
            placeOrderUseCase.execute(PlaceOrderCommand(productId = productId, quantity = Order.MAX_ORDER_QUANTITY + 1))
        }

        assertFalse(catalogCalled)
        assertEquals(0, transactionPort.executions)
        assertEquals(0, orderRepository.count())
    }

    @Test
    fun `nao deve persistir pedido nem abrir transacao quando catalogo rejeitar reserva`() {
        val productId = UUID.randomUUID()
        val insufficientCatalog = ProductCatalogPort { id, _ ->
            throw OrderInsufficientStockException(id, "Estoque insuficiente no catálogo.")
        }
        val notFoundCatalog = ProductCatalogPort { id, _ ->
            throw OrderCatalogProductNotFoundException(id, "Produto inexistente.")
        }
        val unavailableCatalog = ProductCatalogPort { _, _ ->
            throw CatalogServiceUnavailableException("Catálogo indisponível.")
        }

        assertThrows<OrderInsufficientStockException> {
            PlaceOrderUseCase(insufficientCatalog, orderRepository, transactionPort)
                .execute(PlaceOrderCommand(productId = productId, quantity = 99))
        }
        assertThrows<OrderCatalogProductNotFoundException> {
            PlaceOrderUseCase(notFoundCatalog, orderRepository, transactionPort)
                .execute(PlaceOrderCommand(productId = productId, quantity = 1))
        }
        assertThrows<CatalogServiceUnavailableException> {
            PlaceOrderUseCase(unavailableCatalog, orderRepository, transactionPort)
                .execute(PlaceOrderCommand(productId = productId, quantity = 1))
        }
        assertEquals(0, transactionPort.executions)
        assertEquals(0, orderRepository.count())
    }

    @Test
    fun `deve lancar OrderNotFoundException ao consultar pedido inexistente`() {
        val getOrderUseCase = GetOrderUseCase(orderRepository)

        assertThrows<OrderNotFoundException> {
            getOrderUseCase.execute(GetOrderQuery(UUID.randomUUID()))
        }
    }

    private class FakeTransactionPort : TransactionPort {
        var inTransaction: Boolean = false
            private set
        var executions: Int = 0
            private set

        override fun <T> execute(action: () -> T): T {
            inTransaction = true
            executions++
            return try {
                action()
            } finally {
                inTransaction = false
            }
        }
    }

    private inner class FakeOrderRepository : OrderRepositoryPort {
        private val store = linkedMapOf<UUID, Order>()
        var savedInsideTransaction: Boolean = false
            private set

        override fun save(order: Order): Order {
            savedInsideTransaction = transactionPort.inTransaction
            store[order.id.value] = order
            return order
        }

        override fun findById(id: OrderId): Order? = store[id.value]

        fun count(): Int = store.size
    }
}
