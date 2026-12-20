package com.example.kotlin_spring_grpc_template.product.domain.valueobjects

import com.example.kotlin_spring_grpc_template.product.domain.exceptions.InvalidProductCategoryException

/**
 * Categorias válidas de produtos no catálogo.
 */
enum class ProductCategory {
    ELECTRONICS,
    BOOKS,
    HOME,
    OTHER,
    ;

    companion object {
        private const val MAX_RAW_LENGTH = 64

        fun fromRaw(raw: String): ProductCategory {
            if (raw.length > MAX_RAW_LENGTH) {
                throw InvalidProductCategoryException(raw)
            }
            val normalized = raw.trim().uppercase()
            return entries.firstOrNull { it.name == normalized }
                ?: throw InvalidProductCategoryException(raw)
        }
    }
}
