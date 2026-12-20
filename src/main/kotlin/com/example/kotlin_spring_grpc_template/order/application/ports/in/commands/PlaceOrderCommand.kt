package com.example.kotlin_spring_grpc_template.order.application.ports.`in`.commands

import java.util.UUID

data class PlaceOrderCommand(
    val productId: UUID,
    val quantity: Int,
)
