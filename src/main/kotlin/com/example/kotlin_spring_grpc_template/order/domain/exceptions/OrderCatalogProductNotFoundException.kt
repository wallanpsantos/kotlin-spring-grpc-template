package com.example.kotlin_spring_grpc_template.order.domain.exceptions

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import java.util.UUID

class OrderCatalogProductNotFoundException(productId: UUID, detail: String?) : DomainException(
    code = "CATALOG_PRODUCT_NOT_FOUND",
    category = ErrorCategory.NOT_FOUND,
    message = detail?.takeIf { it.isNotBlank() }
        ?: "Produto '$productId' não foi encontrado no serviço de catálogo via gRPC.",
)
