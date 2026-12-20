package com.example.kotlin_spring_grpc_template.order.application.ports.`in`

import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.commands.PlaceOrderCommand
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.results.OrderResult

fun interface PlaceOrderInputPort {
    fun execute(command: PlaceOrderCommand): OrderResult
}
