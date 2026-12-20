package com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands

data class CreateProductCommand(
    val sku: String,
    val name: String,
    val category: String,
    val priceInCents: Long,
    val currency: String = "BRL",
    val initialStock: Int,
)
