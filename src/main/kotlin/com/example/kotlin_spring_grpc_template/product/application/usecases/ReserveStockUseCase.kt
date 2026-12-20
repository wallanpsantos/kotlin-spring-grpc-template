package com.example.kotlin_spring_grpc_template.product.application.usecases

import com.example.kotlin_spring_grpc_template.product.application.mappers.toResult
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.ReserveStockInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.ReserveStockCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import com.example.kotlin_spring_grpc_template.product.application.ports.out.repository.ProductRepositoryPort
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.InsufficientStockException
import com.example.kotlin_spring_grpc_template.product.domain.exceptions.ProductNotFoundException
import com.example.kotlin_spring_grpc_template.product.domain.models.Product
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductId
import com.example.kotlin_spring_grpc_template.shared.application.ports.out.TransactionPort

class ReserveStockUseCase(
    private val productRepositoryPort: ProductRepositoryPort,
    private val transactionPort: TransactionPort,
) : ReserveStockInputPort {

    override fun execute(command: ReserveStockCommand): ProductResult {
        require(command.quantity in 1..Product.MAX_RESERVATION_QUANTITY) {
            "A quantidade para reserva de estoque deve estar entre 1 e ${Product.MAX_RESERVATION_QUANTITY}."
        }

        return transactionPort.execute {
            val productId = ProductId(command.productId)
            val reserved = productRepositoryPort.reserveStock(productId, command.quantity)
            if (reserved != null) {
                return@execute reserved.toResult()
            }
            val existing = productRepositoryPort.findById(productId)
                ?: throw ProductNotFoundException(command.productId)
            throw InsufficientStockException(
                productId = command.productId,
                requested = command.quantity,
                available = existing.stockQuantity,
            )
        }
    }
}
