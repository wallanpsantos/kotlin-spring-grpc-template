package com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries

data class StreamProductsQuery(
    val category: String? = null,
    val maxResults: Int = 20,
) {
    init {
        require(maxResults in 1..100) { "O limite máximo de resultados do stream deve estar entre 1 e 100." }
    }
}
