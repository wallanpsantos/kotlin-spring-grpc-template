package com.example.kotlin_spring_grpc_template.order.domain.exceptions

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import java.util.UUID

class OrderInsufficientStockException(productId: UUID, detail: String?) : DomainException(
    code = "ORDER_INSUFFICIENT_STOCK",
    category = ErrorCategory.BUSINESS_RULE,
    message = detail?.takeIf { it.isNotBlank() }
        ?: "Estoque insuficiente para concluir o pedido do produto '$productId'.",
)
