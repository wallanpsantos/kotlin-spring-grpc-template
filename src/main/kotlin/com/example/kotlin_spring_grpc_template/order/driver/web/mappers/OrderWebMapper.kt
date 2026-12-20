package com.example.kotlin_spring_grpc_template.order.driver.web.mappers

import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.commands.PlaceOrderCommand
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.results.OrderResult
import com.example.kotlin_spring_grpc_template.order.driver.web.dto.request.PlaceOrderWebRequest
import com.example.kotlin_spring_grpc_template.order.driver.web.dto.response.OrderWebResponse

fun PlaceOrderWebRequest.toCommand(): PlaceOrderCommand = PlaceOrderCommand(
    productId = requireNotNull(productId) { "O identificador do produto (productId) é obrigatório." },
    quantity = quantity,
)

fun OrderResult.toWebResponse(): OrderWebResponse = OrderWebResponse(
    id = id,
    productId = productId,
    productSku = productSku,
    productName = productName,
    quantity = quantity,
    unitPriceInCents = unitPriceInCents,
    totalPriceInCents = totalPriceInCents,
    currency = currency,
    status = status,
    createdAt = createdAt,
)
