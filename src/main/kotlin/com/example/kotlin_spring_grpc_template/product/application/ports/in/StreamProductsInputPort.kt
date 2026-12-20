package com.example.kotlin_spring_grpc_template.product.application.ports.`in`

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.StreamProductsQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult

fun interface StreamProductsInputPort {
    fun execute(query: StreamProductsQuery): List<ProductResult>
}
