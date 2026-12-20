package com.example.kotlin_spring_grpc_template.order.application.ports.`in`.results

import java.time.Instant
import java.util.UUID

data class OrderResult(
    val id: UUID,
    val productId: UUID,
    val productSku: String,
    val productName: String,
    val quantity: Int,
    val unitPriceInCents: Long,
    val totalPriceInCents: Long,
    val currency: String,
    val status: String,
    val createdAt: Instant,
)
