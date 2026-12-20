package com.example.kotlin_spring_grpc_template.product.domain.valueobjects

/**
 * Valor monetário representado em centavos (Long) para preservar exatidão
 * e compatibilidade direta com int64 em Protocol Buffers.
 */
data class Money(
    val amountInCents: Long,
    val currency: String = "BRL",
) {
    init {
        require(amountInCents in 0L..MAX_AMOUNT_IN_CENTS) {
            "O valor monetário deve estar entre 0 e $MAX_AMOUNT_IN_CENTS centavos."
        }
        require(CURRENCY_REGEX.matches(currency)) {
            "A moeda deve seguir o padrão ISO-4217 com 3 letras maiúsculas (ex.: BRL, USD)."
        }
    }

    companion object {
        const val MAX_AMOUNT_IN_CENTS: Long = 9_999_999_999_999L
        private val CURRENCY_REGEX = Regex("^[A-Z]{3}$")
    }
}
