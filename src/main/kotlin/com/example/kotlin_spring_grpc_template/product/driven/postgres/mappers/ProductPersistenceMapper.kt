package com.example.kotlin_spring_grpc_template.product.driven.postgres.mappers

import com.example.kotlin_spring_grpc_template.product.domain.models.Product
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.Money
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductCategory
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductId
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.Sku
import com.example.kotlin_spring_grpc_template.product.driven.postgres.entities.ProductEntity

fun ProductEntity.toDomain(): Product = Product.restore(
    id = ProductId(id),
    sku = Sku(sku),
    name = name,
    category = ProductCategory.fromRaw(category),
    price = Money(amountInCents = priceInCents, currency = currency),
    stockQuantity = stockQuantity,
    createdAt = createdAt,
)

fun Product.toNewEntity(): ProductEntity = ProductEntity(
    id = id.value,
    sku = sku.value,
    name = name,
    category = category.name,
    priceInCents = price.amountInCents,
    currency = price.currency,
    stockQuantity = stockQuantity,
    createdAt = createdAt,
    version = null,
)
