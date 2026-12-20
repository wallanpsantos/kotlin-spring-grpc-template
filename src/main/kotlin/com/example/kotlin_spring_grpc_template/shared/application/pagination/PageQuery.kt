package com.example.kotlin_spring_grpc_template.shared.application.pagination

/**
 * Parâmetros puros de paginação sem acoplamento ao Spring Data.
 */
data class PageQuery(
    val page: Int = 0,
    val size: Int = 20,
) {
    init {
        require(page in 0..MAX_PAGE) { "O índice da página deve estar entre 0 e $MAX_PAGE." }
        require(size in 1..MAX_SIZE) { "O tamanho da página deve estar entre 1 e $MAX_SIZE." }
        require(page.toLong() * size.toLong() <= MAX_OFFSET) {
            "O deslocamento de paginação excede o limite máximo permitido ($MAX_OFFSET)."
        }
    }

    companion object {
        const val MAX_PAGE: Int = 10_000
        const val MAX_SIZE: Int = 100
        const val MAX_OFFSET: Long = 100_000L
    }
}
