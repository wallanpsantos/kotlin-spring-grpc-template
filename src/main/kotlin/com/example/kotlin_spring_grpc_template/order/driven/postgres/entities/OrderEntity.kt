package com.example.kotlin_spring_grpc_template.order.driven.postgres.entities

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import java.time.Instant
import java.util.UUID

/**
 * Entidade JPA mutável comum (nunca Kotlin data class) para persistência de pedidos.
 */
@Entity
@Table(name = "orders")
class OrderEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    var id: UUID,

    @Column(name = "product_id", nullable = false)
    var productId: UUID,

    @Column(name = "product_sku", nullable = false, length = 64)
    var productSku: String,

    @Column(name = "product_name", nullable = false, length = 160)
    var productName: String,

    @Column(name = "quantity", nullable = false)
    var quantity: Int,

    @Column(name = "unit_price_in_cents", nullable = false)
    var unitPriceInCents: Long,

    @Column(name = "total_price_in_cents", nullable = false)
    var totalPriceInCents: Long,

    @Column(name = "currency", nullable = false, length = 3)
    var currency: String,

    @Column(name = "status", nullable = false, length = 32)
    var status: String,

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant,

    @Version
    @Column(name = "version", nullable = false)
    var version: Long? = null,
)
