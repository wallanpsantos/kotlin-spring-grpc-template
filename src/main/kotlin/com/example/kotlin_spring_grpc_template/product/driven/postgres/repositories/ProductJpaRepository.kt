package com.example.kotlin_spring_grpc_template.product.driven.postgres.repositories

import com.example.kotlin_spring_grpc_template.product.driven.postgres.entities.ProductEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface ProductJpaRepository : JpaRepository<ProductEntity, UUID> {
    fun findByCategory(category: String, pageable: Pageable): Page<ProductEntity>
    fun findAllByCategory(category: String, pageable: Pageable): List<ProductEntity>

    @Query("SELECT p FROM ProductEntity p")
    fun findSliceAll(pageable: Pageable): List<ProductEntity>

    @Query(
        value = """
            UPDATE products
            SET stock_quantity = stock_quantity - :quantity,
                version = version + 1
            WHERE id = :productId
              AND :quantity > 0
              AND stock_quantity >= :quantity
            RETURNING id, sku, name, category, price_in_cents, currency, stock_quantity, created_at, version
        """,
        nativeQuery = true,
    )
    fun reserveStockAtomically(
        @Param("productId") productId: UUID,
        @Param("quantity") quantity: Int,
    ): ProductEntity?
}
