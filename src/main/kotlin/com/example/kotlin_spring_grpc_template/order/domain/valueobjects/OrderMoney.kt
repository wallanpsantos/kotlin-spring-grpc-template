package com.example.kotlin_spring_grpc_template.order.domain.valueobjects

import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderAmountOverflowException

/**
 * Valor monetário próprio do Bounded Context `order` (módulos irmãos não compartilham tipos de domínio).
 */
data class OrderMoney(
    val amountInCents: Long,
    val currency: String = "BRL",
) {
    init {
        require(amountInCents >= 0) { "O valor monetário do pedido não pode ser negativo." }
        require(CURRENCY_REGEX.matches(currency)) {
            "A moeda do pedido deve seguir o padrão ISO-4217 com 3 letras maiúsculas."
        }
    }

    operator fun times(quantity: Int): OrderMoney {
        require(quantity > 0) { "O multiplicador de quantidade deve ser maior que zero." }
        val total = try {
            Math.multiplyExact(amountInCents, quantity.toLong())
        } catch (exception: ArithmeticException) {
            throw OrderAmountOverflowException(amountInCents, quantity, exception)
        }
        return OrderMoney(amountInCents = total, currency = currency)
    }

    private companion object {
        private val CURRENCY_REGEX = Regex("^[A-Z]{3}$")
    }
}
