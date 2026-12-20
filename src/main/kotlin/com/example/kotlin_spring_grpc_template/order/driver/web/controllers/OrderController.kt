package com.example.kotlin_spring_grpc_template.order.driver.web.controllers

import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.GetOrderInputPort
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.PlaceOrderInputPort
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.queries.GetOrderQuery
import com.example.kotlin_spring_grpc_template.order.driver.web.dto.request.PlaceOrderWebRequest
import com.example.kotlin_spring_grpc_template.order.driver.web.dto.response.OrderWebResponse
import com.example.kotlin_spring_grpc_template.order.driver.web.mappers.toCommand
import com.example.kotlin_spring_grpc_template.order.driver.web.mappers.toWebResponse
import com.example.kotlin_spring_grpc_template.order.driver.web.openapi.OrderOpenApi
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Driving Adapter REST do módulo `order`.
 * Ao receber `POST /api/v1/orders`, o caso de uso aciona o serviço de catálogo via gRPC Client.
 *
 * Rotas, validação e documentação OpenAPI são herdadas de [OrderOpenApi]; não as repita aqui, pois o
 * contrato HTTP deve ter uma única fonte (ADR-005).
 */
@RestController
class OrderController(
    private val placeOrderInputPort: PlaceOrderInputPort,
    private val getOrderInputPort: GetOrderInputPort,
) : OrderOpenApi {

    override fun place(request: PlaceOrderWebRequest): ResponseEntity<OrderWebResponse> {
        val created = placeOrderInputPort.execute(request.toCommand())
        return ResponseEntity.status(HttpStatus.CREATED).body(created.toWebResponse())
    }

    override fun getById(id: UUID): ResponseEntity<OrderWebResponse> {
        val order = getOrderInputPort.execute(GetOrderQuery(id))
        return ResponseEntity.ok(order.toWebResponse())
    }
}
