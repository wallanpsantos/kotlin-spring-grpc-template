package com.example.kotlin_spring_grpc_template.shared.domain

/**
 * Classificação pura de erros de negócio, independente de protocolo de transporte (HTTP ou gRPC).
 */
enum class ErrorCategory {
    NOT_FOUND,
    CONFLICT,
    BUSINESS_RULE,
    VALIDATION,
    UNAUTHORIZED,
    FORBIDDEN,
    EXTERNAL_DEPENDENCY,
}
