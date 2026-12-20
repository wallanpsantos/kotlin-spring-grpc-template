package com.example.kotlin_spring_grpc_template.order.domain.exceptions

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import java.util.UUID

class OrderNotFoundException(orderId: UUID) : DomainException(
    code = "ORDER_NOT_FOUND",
    category = ErrorCategory.NOT_FOUND,
    message = "Pedido com identificador '$orderId' não foi encontrado.",
)
