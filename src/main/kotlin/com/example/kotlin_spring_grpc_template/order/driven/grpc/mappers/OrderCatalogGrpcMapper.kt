package com.example.kotlin_spring_grpc_template.order.driven.grpc.mappers

import com.example.contracts.product.v1.ProductGrpcResponse
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.CatalogProductSnapshot
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderMoney
import java.util.UUID

fun ProductGrpcResponse.toCatalogSnapshot(expectedProductId: UUID): CatalogProductSnapshot {
    val parsedId = try {
        UUID.fromString(id.trim())
    } catch (exception: IllegalArgumentException) {
        throw IllegalArgumentException(
            "O identificador de produto retornado pelo catálogo via gRPC é inválido.",
            exception,
        )
    }
    require(parsedId == expectedProductId) {
        "O identificador retornado pelo catálogo ($parsedId) diverge do produto solicitado ($expectedProductId)."
    }

    return CatalogProductSnapshot(
        productId = parsedId,
        sku = sku,
        name = name,
        unitPrice = OrderMoney(
            amountInCents = priceInCents,
            currency = currency,
        ),
    )
}
