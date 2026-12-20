package com.example.kotlin_spring_grpc_template.order.driven.postgres

import com.example.kotlin_spring_grpc_template.TestcontainersConfiguration
import com.example.kotlin_spring_grpc_template.order.domain.models.Order
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.CatalogProductSnapshot
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderId
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderMoney
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderStatus
import com.example.kotlin_spring_grpc_template.order.driven.postgres.adapters.OrderPostgresAdapter
import com.example.kotlin_spring_grpc_template.order.driven.postgres.repositories.OrderJpaRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Slice de persistência JPA de `OrderPostgresAdapter` contra PostgreSQL 18.4 real (Testcontainers + Flyway).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration::class)
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OrderPostgresAdapterTest {

    @Autowired
    private lateinit var orderJpaRepository: OrderJpaRepository

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var transactionTemplate: TransactionTemplate

    private lateinit var adapter: OrderPostgresAdapter

    @BeforeEach
    fun setUp() {
        jdbcTemplate.execute("TRUNCATE TABLE orders, products")
        adapter = OrderPostgresAdapter(orderJpaRepository)
    }

    @Test
    fun `deve persistir pedido no PostgreSQL e restaurar valores monetarios, quantidade e status`() {
        val productId = UUID.randomUUID()
        val order = Order.place(
            snapshot = CatalogProductSnapshot(
                productId = productId,
                sku = "ORD-JPA-01",
                name = "Headset Studio",
                unitPrice = OrderMoney(amountInCents = 42_000L, currency = "BRL"),
            ),
            quantity = 3,
            now = Instant.parse("2026-12-13T11:00:00Z"),
        )

        val persisted = transactionTemplate.execute { adapter.save(order) }
        val loaded = adapter.findById(order.id)

        assertNotNull(persisted)
        assertNotNull(loaded)
        assertEquals(order.id, loaded.id)
        assertEquals(productId, loaded.productId)
        assertEquals("ORD-JPA-01", loaded.productSku)
        assertEquals("Headset Studio", loaded.productName)
        assertEquals(3, loaded.quantity)
        assertEquals(42_000L, loaded.unitPrice.amountInCents)
        assertEquals(126_000L, loaded.totalPrice.amountInCents)
        assertEquals("BRL", loaded.totalPrice.currency)
        assertEquals(OrderStatus.CONFIRMED, loaded.status)
        assertEquals(order.createdAt, loaded.createdAt)
    }

    @Test
    fun `deve retornar null ao consultar pedido inexistente`() {
        val missing = adapter.findById(OrderId(UUID.randomUUID()))

        assertNull(missing)
    }
}
