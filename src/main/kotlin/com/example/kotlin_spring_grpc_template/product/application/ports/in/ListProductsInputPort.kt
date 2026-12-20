package com.example.kotlin_spring_grpc_template.product.application.ports.`in`

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.ListProductsQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageResult

fun interface ListProductsInputPort {
    fun execute(query: ListProductsQuery): PageResult<ProductResult>
}
