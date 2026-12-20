package com.example.kotlin_spring_grpc_template.order.application.usecases

import com.example.kotlin_spring_grpc_template.order.application.mappers.toResult
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.PlaceOrderInputPort
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.commands.PlaceOrderCommand
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.results.OrderResult
import com.example.kotlin_spring_grpc_template.order.application.ports.out.integration.ProductCatalogPort
import com.example.kotlin_spring_grpc_template.order.application.ports.out.repository.OrderRepositoryPort
import com.example.kotlin_spring_grpc_template.order.domain.models.Order
import com.example.kotlin_spring_grpc_template.shared.application.ports.out.TransactionPort

/**
 * Caso de uso para criação de pedidos.
 *
 * Nota de engenharia: a chamada remota ao catálogo via gRPC (`productCatalogPort.reserveStock`)
 * é executada propositalmente FORA da transação JDBC local (`transactionPort.execute`) para não
 * manter conexões do pool de banco de dados (HikariCP) presas durante I/O de rede.
 */
class PlaceOrderUseCase(
    private val productCatalogPort: ProductCatalogPort,
    private val orderRepositoryPort: OrderRepositoryPort,
    private val transactionPort: TransactionPort,
) : PlaceOrderInputPort {

    override fun execute(command: PlaceOrderCommand): OrderResult {
        require(command.quantity in 1..Order.MAX_ORDER_QUANTITY) {
            "A quantidade do pedido deve estar entre 1 e ${Order.MAX_ORDER_QUANTITY}."
        }

        val reservedProduct = productCatalogPort.reserveStock(
            productId = command.productId,
            quantity = command.quantity,
        )
        val order = Order.place(
            snapshot = reservedProduct,
            quantity = command.quantity,
        )

        return transactionPort.execute {
            orderRepositoryPort.save(order).toResult()
        }
    }
}
