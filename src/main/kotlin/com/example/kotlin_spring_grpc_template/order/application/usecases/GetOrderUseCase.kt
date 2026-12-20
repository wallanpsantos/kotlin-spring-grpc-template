package com.example.kotlin_spring_grpc_template.order.application.usecases

import com.example.kotlin_spring_grpc_template.order.application.mappers.toResult
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.GetOrderInputPort
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.queries.GetOrderQuery
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.results.OrderResult
import com.example.kotlin_spring_grpc_template.order.application.ports.out.repository.OrderRepositoryPort
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderNotFoundException
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderId

class GetOrderUseCase(
    private val orderRepositoryPort: OrderRepositoryPort,
) : GetOrderInputPort {

    override fun execute(query: GetOrderQuery): OrderResult {
        val order = orderRepositoryPort.findById(OrderId(query.orderId))
            ?: throw OrderNotFoundException(query.orderId)
        return order.toResult()
    }
}
