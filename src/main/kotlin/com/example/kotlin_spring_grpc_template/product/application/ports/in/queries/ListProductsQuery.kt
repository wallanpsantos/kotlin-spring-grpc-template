package com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries

import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageQuery

data class ListProductsQuery(
    val category: String? = null,
    val pageQuery: PageQuery = PageQuery(),
)
