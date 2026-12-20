package com.example.kotlin_spring_grpc_template.product.application.usecases

import com.example.kotlin_spring_grpc_template.product.application.mappers.toResult
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.CreateProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.CreateProductCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import com.example.kotlin_spring_grpc_template.product.application.ports.out.repository.ProductRepositoryPort
import com.example.kotlin_spring_grpc_template.product.domain.models.Product
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.Money
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.ProductCategory
import com.example.kotlin_spring_grpc_template.product.domain.valueobjects.Sku
import com.example.kotlin_spring_grpc_template.shared.application.ports.out.TransactionPort

class CreateProductUseCase(
    private val productRepositoryPort: ProductRepositoryPort,
    private val transactionPort: TransactionPort,
) : CreateProductInputPort {

    override fun execute(command: CreateProductCommand): ProductResult {
        val sku = Sku.of(command.sku)
        val category = ProductCategory.fromRaw(command.category)
        val price = Money(
            amountInCents = command.priceInCents,
            currency = command.currency.trim().uppercase(),
        )
        val product = Product.create(
            sku = sku,
            name = command.name,
            category = category,
            price = price,
            initialStock = command.initialStock,
        )

        return transactionPort.execute {
            productRepositoryPort.create(product).toResult()
        }
    }
}
