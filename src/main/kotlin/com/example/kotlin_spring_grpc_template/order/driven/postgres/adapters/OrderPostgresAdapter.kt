package com.example.kotlin_spring_grpc_template.order.driven.postgres.adapters

import com.example.kotlin_spring_grpc_template.order.application.ports.out.repository.OrderRepositoryPort
import com.example.kotlin_spring_grpc_template.order.domain.models.Order
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderId
import com.example.kotlin_spring_grpc_template.order.driven.postgres.mappers.toDomain
import com.example.kotlin_spring_grpc_template.order.driven.postgres.mappers.toNewEntity
import com.example.kotlin_spring_grpc_template.order.driven.postgres.repositories.OrderJpaRepository

class OrderPostgresAdapter(
    private val jpaRepository: OrderJpaRepository,
) : OrderRepositoryPort {

    override fun save(order: Order): Order =
        jpaRepository.saveAndFlush(order.toNewEntity()).toDomain()

    override fun findById(id: OrderId): Order? =
        jpaRepository.findById(id.value)
            .map { it.toDomain() }
            .orElse(null)
}
