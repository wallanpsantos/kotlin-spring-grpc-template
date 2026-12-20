package com.example.kotlin_spring_grpc_template.order.application.ports.`in`.queries

import java.util.UUID

data class GetOrderQuery(
    val orderId: UUID,
)
