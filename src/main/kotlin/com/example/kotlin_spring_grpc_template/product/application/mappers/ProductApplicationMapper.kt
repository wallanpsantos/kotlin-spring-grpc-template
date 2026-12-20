package com.example.kotlin_spring_grpc_template.product.application.mappers

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import com.example.kotlin_spring_grpc_template.product.domain.models.Product

fun Product.toResult(): ProductResult = ProductResult(
    id = id.value,
    sku = sku.value,
    name = name,
    category = category.name,
    priceInCents = price.amountInCents,
    currency = price.currency,
    stockQuantity = stockQuantity,
    createdAt = createdAt,
)
