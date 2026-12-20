package com.example.kotlin_spring_grpc_template.product.domain.exceptions

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import java.util.UUID

class InsufficientStockException(
    productId: UUID,
    requested: Int,
    available: Int,
) : DomainException(
    code = "INSUFFICIENT_STOCK",
    category = ErrorCategory.BUSINESS_RULE,
    message = "Estoque insuficiente para o produto '$productId': solicitado=$requested, disponível=$available.",
)
