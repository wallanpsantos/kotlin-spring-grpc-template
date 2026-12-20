package com.example.kotlin_spring_grpc_template.product.domain.exceptions

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory

class DuplicateSkuException(sku: String) : DomainException(
    code = "DUPLICATE_SKU",
    category = ErrorCategory.CONFLICT,
    message = "Já existe um produto cadastrado com o SKU '$sku'.",
)
