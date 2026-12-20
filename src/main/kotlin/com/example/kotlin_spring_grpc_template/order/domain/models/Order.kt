package com.example.kotlin_spring_grpc_template.order.domain.models

import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.CatalogProductSnapshot
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderId
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderMoney
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.OrderStatus
import java.time.Instant
import java.util.UUID

/**
 * Aggregate Root de pedidos, criado após reserva bem-sucedida de estoque no catálogo via gRPC.
 */
class Order private constructor(
    val id: OrderId,
    val productId: UUID,
    val productSku: String,
    val productName: String,
    val quantity: Int,
    val unitPrice: OrderMoney,
    val totalPrice: OrderMoney,
    val status: OrderStatus,
    val createdAt: Instant,
) {
    init {
        require(quantity in 1..MAX_ORDER_QUANTITY) {
            "A quantidade do pedido deve estar entre 1 e $MAX_ORDER_QUANTITY."
        }
        require(productSku.isNotBlank()) { "O SKU do produto no pedido não pode estar em branco." }
        require(productSku.length <= 64) { "O SKU do produto no pedido deve ter no máximo 64 caracteres." }
        require(productSku.none { it.isISOControl() }) {
            "O SKU do produto no pedido não pode conter caracteres de controle."
        }
        require(productName.isNotBlank()) { "O nome do produto no pedido não pode estar em branco." }
        require(productName.length <= 160) { "O nome do produto no pedido deve ter no máximo 160 caracteres." }
        require(productName.none { it.isISOControl() }) {
            "O nome do produto no pedido não pode conter caracteres de controle."
        }
        require(unitPrice.currency == totalPrice.currency) {
            "A moeda do preço unitário e do total do pedido deve ser a mesma."
        }
    }

    companion object {
        const val MAX_ORDER_QUANTITY: Int = 100_000

        fun place(
            snapshot: CatalogProductSnapshot,
            quantity: Int,
            now: Instant = Instant.now(),
        ): Order {
            require(quantity in 1..MAX_ORDER_QUANTITY) {
                "A quantidade do pedido deve estar entre 1 e $MAX_ORDER_QUANTITY."
            }
            return Order(
                id = OrderId.generate(),
                productId = snapshot.productId,
                productSku = snapshot.sku,
                productName = snapshot.name,
                quantity = quantity,
                unitPrice = snapshot.unitPrice,
                totalPrice = snapshot.unitPrice * quantity,
                status = OrderStatus.CONFIRMED,
                createdAt = now,
            )
        }

        fun restore(
            id: OrderId,
            productId: UUID,
            productSku: String,
            productName: String,
            quantity: Int,
            unitPrice: OrderMoney,
            totalPrice: OrderMoney,
            status: OrderStatus,
            createdAt: Instant,
        ): Order = Order(
            id = id,
            productId = productId,
            productSku = productSku,
            productName = productName,
            quantity = quantity,
            unitPrice = unitPrice,
            totalPrice = totalPrice,
            status = status,
            createdAt = createdAt,
        )
    }
}
