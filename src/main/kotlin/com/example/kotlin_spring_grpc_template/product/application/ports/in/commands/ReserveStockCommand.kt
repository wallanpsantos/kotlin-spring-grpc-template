package com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands

import java.util.UUID

data class ReserveStockCommand(
    val productId: UUID,
    val quantity: Int,
)
