package com.example.kotlin_spring_grpc_template.product.application.ports.`in`

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.CreateProductCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult

fun interface CreateProductInputPort {
    fun execute(command: CreateProductCommand): ProductResult
}
