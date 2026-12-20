package com.example.kotlin_spring_grpc_template.shared.domain

/**
 * Exceção base para todas as falhas de domínio da aplicação.
 * Cada exceção carrega um código estável e uma categoria de negócio traduzida
 * nas bordas de transporte (HTTP RFC 9457 ou gRPC Status + Metadata).
 */
abstract class DomainException(
    val code: String,
    val category: ErrorCategory,
    override val message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
