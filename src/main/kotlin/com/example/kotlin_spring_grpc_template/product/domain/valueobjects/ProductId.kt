package com.example.kotlin_spring_grpc_template.product.domain.valueobjects

import com.example.kotlin_spring_grpc_template.shared.domain.EntityId
import java.util.UUID

/**
 * Identificador fortemente tipado para o agregado Product.
 */
@JvmInline
value class ProductId(override val value: UUID) : EntityId<UUID> {
    companion object {
        fun generate(): ProductId = ProductId(UUID.randomUUID())
    }
}
