package com.example.kotlin_spring_grpc_template.product.domain.exceptions

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory

class InvalidProductCategoryException(rawCategory: String) : DomainException(
    code = "INVALID_PRODUCT_CATEGORY",
    category = ErrorCategory.VALIDATION,
    message = "Categoria de produto inválida: '${sanitize(rawCategory)}'. Valores aceitos: ELECTRONICS, BOOKS, HOME, OTHER.",
) {
    private companion object {
        private const val MAX_LOGGED_LENGTH = 32

        private fun sanitize(raw: String): String {
            val cleaned = buildString(minOf(raw.length, MAX_LOGGED_LENGTH + 1)) {
                for (ch in raw) {
                    if (!ch.isISOControl()) {
                        append(ch)
                        if (length > MAX_LOGGED_LENGTH) break
                    }
                }
            }
            return if (cleaned.length > MAX_LOGGED_LENGTH) {
                "${cleaned.substring(0, MAX_LOGGED_LENGTH)}..."
            } else {
                cleaned
            }
        }
    }
}
