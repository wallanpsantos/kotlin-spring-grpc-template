package com.example.kotlin_spring_grpc_template.product.domain.models

import com.example.kotlin_spring_grpc_template.product.domain.exceptions.InsufficientStockException
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.Money
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductCategory
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductId
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.Sku
import java.time.Instant

/**
 * Aggregate Root do catálogo de produtos, protegendo invariantes de nome, preço e estoque.
 */
class Product private constructor(
    val id: ProductId,
    val sku: Sku,
    val name: String,
    val category: ProductCategory,
    val price: Money,
    val stockQuantity: Int,
    val createdAt: Instant,
) {
    init {
        require(name.isNotBlank()) { "O nome do produto não pode estar em branco." }
        require(name.length <= 160) { "O nome do produto deve ter no máximo 160 caracteres." }
        require(name.none { it.isISOControl() }) { "O nome do produto não pode conter caracteres de controle." }
        require(stockQuantity >= 0) { "A quantidade em estoque não pode ser negativa." }
    }

    fun reserveStock(quantity: Int): Product {
        require(quantity in 1..MAX_RESERVATION_QUANTITY) {
            "A quantidade para reserva de estoque deve estar entre 1 e $MAX_RESERVATION_QUANTITY."
        }
        if (quantity > stockQuantity) {
            throw InsufficientStockException(
                productId = id.value,
                requested = quantity,
                available = stockQuantity,
            )
        }
        return Product(
            id = id,
            sku = sku,
            name = name,
            category = category,
            price = price,
            stockQuantity = stockQuantity - quantity,
            createdAt = createdAt,
        )
    }

    companion object {
        const val MAX_RESERVATION_QUANTITY: Int = 100_000

        fun create(
            sku: Sku,
            name: String,
            category: ProductCategory,
            price: Money,
            initialStock: Int,
            now: Instant = Instant.now(),
        ): Product = Product(
            id = ProductId.generate(),
            sku = sku,
            name = name.trim(),
            category = category,
            price = price,
            stockQuantity = initialStock,
            createdAt = now,
        )

        fun restore(
            id: ProductId,
            sku: Sku,
            name: String,
            category: ProductCategory,
            price: Money,
            stockQuantity: Int,
            createdAt: Instant,
        ): Product = Product(
            id = id,
            sku = sku,
            name = name,
            category = category,
            price = price,
            stockQuantity = stockQuantity,
            createdAt = createdAt,
        )
    }
}
