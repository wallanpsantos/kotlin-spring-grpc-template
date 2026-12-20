package com.example.kotlin_spring_grpc_template.product.driven.postgres.adapters

import com.example.kotlin_spring_grpc_template.product.application.ports.out.repository.ProductRepositoryPort
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.DuplicateSkuException
import com.example.kotlin_spring_grpc_template.product.domain.models.Product
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductCategory
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductId
import com.example.kotlin_spring_grpc_template.product.driven.postgres.mappers.toDomain
import com.example.kotlin_spring_grpc_template.product.driven.postgres.mappers.toNewEntity
import com.example.kotlin_spring_grpc_template.product.driven.postgres.repositories.ProductJpaRepository
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageQuery
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageResult
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort

/**
 * Adaptador de persistência PostgreSQL via Spring Data JPA para o catálogo de produtos.
 */
class ProductPostgresAdapter(
    private val jpaRepository: ProductJpaRepository,
) : ProductRepositoryPort {

    override fun create(product: Product): Product {
        try {
            return jpaRepository.saveAndFlush(product.toNewEntity()).toDomain()
        } catch (exception: DataIntegrityViolationException) {
            if (isDuplicateSkuViolation(exception)) {
                throw DuplicateSkuException(product.sku.value)
            }
            throw exception
        }
    }

    override fun reserveStock(id: ProductId, quantity: Int): Product? {
        require(quantity > 0) { "A quantidade para reserva de estoque deve ser maior que zero." }
        return jpaRepository.reserveStockAtomically(id.value, quantity)?.toDomain()
    }

    override fun findById(id: ProductId): Product? =
        jpaRepository.findById(id.value)
            .map { it.toDomain() }
            .orElse(null)

    override fun findAll(category: ProductCategory?, pageQuery: PageQuery): PageResult<Product> {
        val pageable = PageRequest.of(
            pageQuery.page,
            pageQuery.size,
            LIST_SORT,
        )
        val page = if (category != null) {
            jpaRepository.findByCategory(category.name, pageable)
        } else {
            jpaRepository.findAll(pageable)
        }

        return PageResult(
            items = page.content.map { it.toDomain() },
            page = page.number,
            size = page.size,
            totalElements = page.totalElements,
            totalPages = page.totalPages,
        )
    }

    override fun findSlice(category: ProductCategory?, limit: Int): List<Product> {
        val pageable = PageRequest.of(
            0,
            limit,
            LIST_SORT,
        )
        val entities = if (category != null) {
            jpaRepository.findAllByCategory(category.name, pageable)
        } else {
            jpaRepository.findSliceAll(pageable)
        }
        return entities.map { it.toDomain() }
    }

    private fun isDuplicateSkuViolation(exception: DataIntegrityViolationException): Boolean =
        generateSequence<Throwable>(exception) { it.cause }.any { cause ->
            when (cause) {
                is ConstraintViolationException ->
                    cause.constraintName.equals(SKU_UNIQUE_CONSTRAINT, ignoreCase = true) ||
                            (cause.message?.contains(SKU_UNIQUE_CONSTRAINT, ignoreCase = true) == true)

                else -> cause.message?.contains(SKU_UNIQUE_CONSTRAINT, ignoreCase = true) == true
            }
        }

    private companion object {
        private const val SKU_UNIQUE_CONSTRAINT = "uk_products_sku"
        private val LIST_SORT: Sort = Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id"))
    }
}
