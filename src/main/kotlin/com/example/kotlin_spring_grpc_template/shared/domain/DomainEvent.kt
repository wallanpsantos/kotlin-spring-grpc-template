package com.example.kotlin_spring_grpc_template.shared.domain

import java.time.Instant
import java.util.UUID

/**
 * Contrato base imutável para eventos de domínio emitidos pelos agregados.
 */
interface DomainEvent {
    val eventId: UUID
    val occurredAt: Instant
}
