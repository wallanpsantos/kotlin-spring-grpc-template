package com.example.kotlin_spring_grpc_template.product.domain.exceptions

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import java.util.UUID

class ProductNotFoundException(productId: UUID) : DomainException(
    code = "PRODUCT_NOT_FOUND",
    category = ErrorCategory.NOT_FOUND,
    message = "Produto com identificador '$productId' não foi encontrado no catálogo.",
)
