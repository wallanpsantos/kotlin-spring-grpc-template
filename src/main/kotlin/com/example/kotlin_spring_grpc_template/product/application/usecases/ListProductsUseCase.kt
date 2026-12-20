package com.example.kotlin_spring_grpc_template.product.application.usecases

import com.example.kotlin_spring_grpc_template.product.application.mappers.toResult
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.ListProductsInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.ListProductsQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import com.example.kotlin_spring_grpc_template.product.application.ports.out.repository.ProductRepositoryPort
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductCategory
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageResult

class ListProductsUseCase(
    private val productRepositoryPort: ProductRepositoryPort,
) : ListProductsInputPort {

    override fun execute(query: ListProductsQuery): PageResult<ProductResult> {
        val category = query.category
            ?.takeIf { it.isNotBlank() }
            ?.let(ProductCategory::fromRaw)

        val page = productRepositoryPort.findAll(category, query.pageQuery)
        return page.map { it.toResult() }
    }
}
