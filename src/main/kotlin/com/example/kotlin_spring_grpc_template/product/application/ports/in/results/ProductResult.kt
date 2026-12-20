package com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results

import java.time.Instant
import java.util.UUID

data class ProductResult(
    val id: UUID,
    val sku: String,
    val name: String,
    val category: String,
    val priceInCents: Long,
    val currency: String,
    val stockQuantity: Int,
    val createdAt: Instant,
)
