package com.example.kotlin_spring_grpc_template.order.domain.exceptions

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory

class OrderAmountOverflowException(
    unitPriceInCents: Long,
    quantity: Int,
    cause: Throwable? = null,
) : DomainException(
    code = "ORDER_AMOUNT_OVERFLOW",
    category = ErrorCategory.BUSINESS_RULE,
    message = "O valor total do pedido excede o limite suportado para preço unitário ($unitPriceInCents centavos) e quantidade ($quantity).",
    cause = cause,
)
