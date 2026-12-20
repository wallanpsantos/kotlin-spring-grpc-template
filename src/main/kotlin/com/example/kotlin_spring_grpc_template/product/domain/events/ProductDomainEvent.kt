package com.example.kotlin_spring_grpc_template.product.domain.events

import com.example.kotlin_spring_grpc_template.shared.domain.DomainEvent
import java.time.Instant
import java.util.UUID

/**
 * Eventos de domínio imutáveis do agregado Product.
 */
sealed interface ProductDomainEvent : DomainEvent {

    data class ProductCreatedDomainEvent(
        override val eventId: UUID = UUID.randomUUID(),
        override val occurredAt: Instant = Instant.now(),
        val productId: UUID,
        val sku: String,
    ) : ProductDomainEvent

    data class StockReservedDomainEvent(
        override val eventId: UUID = UUID.randomUUID(),
        override val occurredAt: Instant = Instant.now(),
        val productId: UUID,
        val reservedQuantity: Int,
        val remainingStock: Int,
    ) : ProductDomainEvent
}
