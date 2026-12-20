package com.example.kotlin_spring_grpc_template.order.domain.valueobjects

import java.util.UUID

/**
 * Snapshot imutável dos dados do produto obtidos via contrato gRPC no momento da reserva.
 */
data class CatalogProductSnapshot(
    val productId: UUID,
    val sku: String,
    val name: String,
    val unitPrice: OrderMoney,
) {
    init {
        require(sku.isNotBlank()) { "O SKU do produto reservado não pode estar em branco." }
        require(sku.length <= 64) { "O SKU do produto reservado deve ter no máximo 64 caracteres." }
        require(sku.none { it.isISOControl() }) {
            "O SKU do produto reservado não pode conter caracteres de controle."
        }
        require(name.isNotBlank()) { "O nome do produto reservado não pode estar em branco." }
        require(name.length <= 160) { "O nome do produto reservado deve ter no máximo 160 caracteres." }
        require(name.none { it.isISOControl() }) {
            "O nome do produto reservado não pode conter caracteres de controle."
        }
    }
}
