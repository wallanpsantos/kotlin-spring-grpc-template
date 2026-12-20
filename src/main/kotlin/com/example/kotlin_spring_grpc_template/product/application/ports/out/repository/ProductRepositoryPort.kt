package com.example.kotlin_spring_grpc_template.product.application.ports.out.repository

import com.example.kotlin_spring_grpc_template.product.domain.models.Product
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductCategory
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductId
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageQuery
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageResult

interface ProductRepositoryPort {
    fun create(product: Product): Product
    fun reserveStock(id: ProductId, quantity: Int): Product?
    fun findById(id: ProductId): Product?
    fun findAll(category: ProductCategory?, pageQuery: PageQuery): PageResult<Product>
    fun findSlice(category: ProductCategory?, limit: Int): List<Product>
}
