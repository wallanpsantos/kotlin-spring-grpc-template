package com.example.kotlin_spring_grpc_template.product.application.usecases

import com.example.kotlin_spring_grpc_template.product.application.mappers.toResult
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.StreamProductsInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.StreamProductsQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import com.example.kotlin_spring_grpc_template.product.application.ports.out.repository.ProductRepositoryPort
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductCategory

class StreamProductsUseCase(
    private val productRepositoryPort: ProductRepositoryPort,
) : StreamProductsInputPort {

    override fun execute(query: StreamProductsQuery): List<ProductResult> {
        val category = query.category
            ?.takeIf { it.isNotBlank() }
            ?.let(ProductCategory::fromRaw)

        return productRepositoryPort.findSlice(category, query.maxResults)
            .map { it.toResult() }
    }
}
