package com.example.kotlin_spring_grpc_template.order.domain.exceptions

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory

class CatalogServiceUnavailableException(
    message: String,
    cause: Throwable? = null,
) : DomainException(
    code = "CATALOG_SERVICE_UNAVAILABLE",
    category = ErrorCategory.EXTERNAL_DEPENDENCY,
    message = message,
    cause = cause,
)
