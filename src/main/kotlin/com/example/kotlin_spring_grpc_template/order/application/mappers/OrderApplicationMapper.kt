package com.example.kotlin_spring_grpc_template.order.application.mappers

import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.results.OrderResult
import com.example.kotlin_spring_grpc_template.order.domain.models.Order

fun Order.toResult(): OrderResult = OrderResult(
    id = id.value,
    productId = productId,
    productSku = productSku,
    productName = productName,
    quantity = quantity,
    unitPriceInCents = unitPrice.amountInCents,
    totalPriceInCents = totalPrice.amountInCents,
    currency = totalPrice.currency,
    status = status.name,
    createdAt = createdAt,
)
