package com.example.kotlin_spring_grpc_template.product.domain.valueobjects

/**
 * Código SKU normalizado em maiúsculas com letras, números e hífen.
 */
@JvmInline
value class Sku(val value: String) {
    init {
        require(value.isNotBlank()) { "O SKU do produto não pode estar em branco." }
        require(SKU_REGEX.matches(value)) {
            "O SKU informado é inválido. Utilize entre 3 e 64 caracteres alfanuméricos maiúsculos ou hífen."
        }
    }

    companion object {
        private const val MAX_RAW_LENGTH = 128
        private val SKU_REGEX = Regex("^[A-Z0-9-]{3,64}$")

        fun of(raw: String): Sku {
            require(raw.length <= MAX_RAW_LENGTH) { "O SKU informado excede o tamanho máximo permitido." }
            return Sku(raw.trim().uppercase())
        }
    }
}
