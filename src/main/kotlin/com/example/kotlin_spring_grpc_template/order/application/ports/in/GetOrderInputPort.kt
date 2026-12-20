package com.example.kotlin_spring_grpc_template.order.application.ports.`in`

import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.queries.GetOrderQuery
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.results.OrderResult

fun interface GetOrderInputPort {
    fun execute(query: GetOrderQuery): OrderResult
}
