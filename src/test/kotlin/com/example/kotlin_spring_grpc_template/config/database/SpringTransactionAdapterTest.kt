package com.example.kotlin_spring_grpc_template.config.database

import com.example.kotlin_spring_grpc_template.TestcontainersConfiguration
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderNotFoundException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals

/**
 * Slice de transação de `SpringTransactionAdapter` contra PostgreSQL 18.4 real comprovando commit e rollback real.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration::class, SpringTransactionAdapter::class)
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SpringTransactionAdapterTest {

    @Autowired
    private lateinit var transactionAdapter: SpringTransactionAdapter

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @BeforeEach
    fun cleanDatabase() {
        jdbcTemplate.execute("TRUNCATE TABLE orders, products")
    }

    @Test
    fun `deve realizar commit em execucao normal e rollback completo no PostgreSQL quando excecao ocorrer`() {
        val committedId = UUID.randomUUID()
        transactionAdapter.execute {
            insertProduct(committedId, "TX-COMMIT-01")
        }
        assertEquals(1, countProductsById(committedId))

        val rolledBackDomainId = UUID.randomUUID()
        assertThrows<OrderNotFoundException> {
            transactionAdapter.execute {
                insertProduct(rolledBackDomainId, "TX-ROLLBACK-DOM")
                throw OrderNotFoundException(rolledBackDomainId)
            }
        }
        assertEquals(0, countProductsById(rolledBackDomainId))

        val rolledBackArgId = UUID.randomUUID()
        assertThrows<IllegalArgumentException> {
            transactionAdapter.execute {
                insertProduct(rolledBackArgId, "TX-ROLLBACK-ARG")
                throw IllegalArgumentException("Falha simulada após escrita parcial.")
            }
        }
        assertEquals(0, countProductsById(rolledBackArgId))
    }

    private fun insertProduct(id: UUID, sku: String) {
        jdbcTemplate.update(
            """
            INSERT INTO products (id, sku, name, category, price_in_cents, currency, stock_quantity, created_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            id,
            sku,
            "Produto $sku",
            "ELECTRONICS",
            10_000L,
            "BRL",
            5,
            java.sql.Timestamp.from(Instant.parse("2026-12-13T10:00:00Z")),
            0L,
        )
    }

    private fun countProductsById(id: UUID): Int =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM products WHERE id = ?", Int::class.java, id) ?: 0
}
