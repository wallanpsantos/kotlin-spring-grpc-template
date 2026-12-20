package com.example.kotlin_spring_grpc_template.product.driver.web.mappers

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.CreateProductCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import com.example.kotlin_spring_grpc_template.product.driver.web.dto.request.CreateProductWebRequest
import com.example.kotlin_spring_grpc_template.product.driver.web.dto.response.ProductWebResponse

fun CreateProductWebRequest.toCommand(): CreateProductCommand = CreateProductCommand(
    sku = sku,
    name = name,
    category = category,
    priceInCents = priceInCents,
    currency = currency,
    initialStock = initialStock,
)

fun ProductResult.toWebResponse(): ProductWebResponse = ProductWebResponse(
    id = id,
    sku = sku,
    name = name,
    category = category,
    priceInCents = priceInCents,
    currency = currency,
    stockQuantity = stockQuantity,
    createdAt = createdAt,
)
