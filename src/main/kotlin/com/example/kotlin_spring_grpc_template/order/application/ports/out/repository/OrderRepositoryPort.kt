package com.example.kotlin_spring_grpc_template.order.application.ports.out.repository

import com.example.kotlin_spring_grpc_template.order.domain.models.Order
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderId

interface OrderRepositoryPort {
    fun save(order: Order): Order
    fun findById(id: OrderId): Order?
}
