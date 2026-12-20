package com.example.kotlin_spring_grpc_template.product.application.usecases

import com.example.kotlin_spring_grpc_template.product.application.mappers.toResult
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.GetProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.GetProductQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import com.example.kotlin_spring_grpc_template.product.application.ports.out.repository.ProductRepositoryPort
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.ProductNotFoundException
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductId

class GetProductUseCase(
    private val productRepositoryPort: ProductRepositoryPort,
) : GetProductInputPort {

    override fun execute(query: GetProductQuery): ProductResult {
        val product = productRepositoryPort.findById(ProductId(query.productId))
            ?: throw ProductNotFoundException(query.productId)
        return product.toResult()
    }
}
