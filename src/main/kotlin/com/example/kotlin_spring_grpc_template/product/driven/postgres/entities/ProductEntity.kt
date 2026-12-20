package com.example.kotlin_spring_grpc_template.product.driven.postgres.entities

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import java.time.Instant
import java.util.UUID

/**
 * Entidade JPA mutável comum (nunca Kotlin data class) com Optimistic Locking (@Version).
 */
@Entity
@Table(name = "products")
class ProductEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    var id: UUID,

    @Column(name = "sku", nullable = false, unique = true, length = 64)
    var sku: String,

    @Column(name = "name", nullable = false, length = 160)
    var name: String,

    @Column(name = "category", nullable = false, length = 32)
    var category: String,

    @Column(name = "price_in_cents", nullable = false)
    var priceInCents: Long,

    @Column(name = "currency", nullable = false, length = 3)
    var currency: String,

    @Column(name = "stock_quantity", nullable = false)
    var stockQuantity: Int,

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant,

    @Version
    @Column(name = "version", nullable = false)
    var version: Long? = null,
)
