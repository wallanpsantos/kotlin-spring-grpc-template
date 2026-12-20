package com.example.kotlin_spring_grpc_template.order.driven.postgres.mappers

import com.example.kotlin_spring_grpc_template.order.domain.models.Order
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderId
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderMoney
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderStatus
import com.example.kotlin_spring_grpc_template.order.driven.postgres.entities.OrderEntity

fun OrderEntity.toDomain(): Order = Order.restore(
    id = OrderId(id),
    productId = productId,
    productSku = productSku,
    productName = productName,
    quantity = quantity,
    unitPrice = OrderMoney(amountInCents = unitPriceInCents, currency = currency),
    totalPrice = OrderMoney(amountInCents = totalPriceInCents, currency = currency),
    status = OrderStatus.valueOf(status),
    createdAt = createdAt,
)

fun Order.toNewEntity(): OrderEntity = OrderEntity(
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
    version = null,
)
