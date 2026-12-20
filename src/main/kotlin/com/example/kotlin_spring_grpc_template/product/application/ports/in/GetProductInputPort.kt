package com.example.kotlin_spring_grpc_template.product.application.ports.`in`

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.GetProductQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult

fun interface GetProductInputPort {
    fun execute(query: GetProductQuery): ProductResult
}
