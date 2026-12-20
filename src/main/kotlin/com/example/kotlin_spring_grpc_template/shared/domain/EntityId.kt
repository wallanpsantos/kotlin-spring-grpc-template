package com.example.kotlin_spring_grpc_template.shared.domain

/**
 * Contrato base para identificadores fortemente tipados de entidades e agregados.
 */
interface EntityId<T> {
    val value: T
}
