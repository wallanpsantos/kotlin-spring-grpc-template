package com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries

import java.util.UUID

data class GetProductQuery(
    val productId: UUID,
)
