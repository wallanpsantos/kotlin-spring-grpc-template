package com.example.kotlin_spring_grpc_template.shared.application.ports.out

/**
 * Porta transversal pura para demarcação transacional sem acoplar casos de uso ao @Transactional do Spring.
 */
interface TransactionPort {
    fun <T> execute(action: () -> T): T
}
