package com.example.kotlin_spring_grpc_template.order.application.ports.out.integration

import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.CatalogProductSnapshot
import java.util.UUID

/**
 * Porta de saída pura para integração com o catálogo de produtos (implementada via gRPC Client).
 */
fun interface ProductCatalogPort {
    fun reserveStock(productId: UUID, quantity: Int): CatalogProductSnapshot
}
