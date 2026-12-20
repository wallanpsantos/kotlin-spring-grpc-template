package com.example.kotlin_spring_grpc_template.order.domain.valueobjects

import com.example.kotlin_spring_grpc_template.shared.domain.EntityId
import java.util.UUID

@JvmInline
value class OrderId(override val value: UUID) : EntityId<UUID> {
    companion object {
        fun generate(): OrderId = OrderId(UUID.randomUUID())
    }
}
