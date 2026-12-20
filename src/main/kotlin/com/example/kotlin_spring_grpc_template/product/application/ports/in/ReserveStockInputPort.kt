package com.example.kotlin_spring_grpc_template.product.application.ports.`in`

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.ReserveStockCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult

fun interface ReserveStockInputPort {
    fun execute(command: ReserveStockCommand): ProductResult
}
