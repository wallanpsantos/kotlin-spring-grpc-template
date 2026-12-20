package com.example.kotlin_spring_grpc_template.config.database

import com.example.kotlin_spring_grpc_template.shared.application.ports.out.TransactionPort
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/**
 * Implementação Spring para a porta pura de transação usando TransactionTemplate.
 */
@Component
class SpringTransactionAdapter(
    private val transactionTemplate: TransactionTemplate,
) : TransactionPort {

    override fun <T> execute(action: () -> T): T =
        transactionTemplate.execute { action() }
}
