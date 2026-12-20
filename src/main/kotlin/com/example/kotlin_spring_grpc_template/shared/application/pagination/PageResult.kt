package com.example.kotlin_spring_grpc_template.shared.application.pagination

/**
 * Resultado paginado puro sem vazamento de tipos do Spring Data para o core.
 */
data class PageResult<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
) {
    fun <R> map(transform: (T) -> R): PageResult<R> = PageResult(
        items = items.map(transform),
        page = page,
        size = size,
        totalElements = totalElements,
        totalPages = totalPages,
    )
}
