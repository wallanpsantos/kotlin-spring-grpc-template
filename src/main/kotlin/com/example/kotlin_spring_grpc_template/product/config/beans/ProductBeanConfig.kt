package com.example.kotlin_spring_grpc_template.product.config.beans

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.CreateProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.GetProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.ListProductsInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.ReserveStockInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.StreamProductsInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.out.repository.ProductRepositoryPort
import com.example.kotlin_spring_grpc_template.product.application.usecases.CreateProductUseCase
import com.example.kotlin_spring_grpc_template.product.application.usecases.GetProductUseCase
import com.example.kotlin_spring_grpc_template.product.application.usecases.ListProductsUseCase
import com.example.kotlin_spring_grpc_template.product.application.usecases.ReserveStockUseCase
import com.example.kotlin_spring_grpc_template.product.application.usecases.StreamProductsUseCase
import com.example.kotlin_spring_grpc_template.product.driven.postgres.adapters.ProductPostgresAdapter
import com.example.kotlin_spring_grpc_template.product.driven.postgres.repositories.ProductJpaRepository
import com.example.kotlin_spring_grpc_template.shared.application.ports.out.TransactionPort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class ProductBeanConfig {

    @Bean
    fun productRepositoryPort(jpaRepository: ProductJpaRepository): ProductRepositoryPort =
        ProductPostgresAdapter(jpaRepository)

    @Bean
    fun createProductInputPort(
        productRepositoryPort: ProductRepositoryPort,
        transactionPort: TransactionPort,
    ): CreateProductInputPort = CreateProductUseCase(productRepositoryPort, transactionPort)

    @Bean
    fun getProductInputPort(
        productRepositoryPort: ProductRepositoryPort,
    ): GetProductInputPort = GetProductUseCase(productRepositoryPort)

    @Bean
    fun listProductsInputPort(
        productRepositoryPort: ProductRepositoryPort,
    ): ListProductsInputPort = ListProductsUseCase(productRepositoryPort)

    @Bean
    fun streamProductsInputPort(
        productRepositoryPort: ProductRepositoryPort,
    ): StreamProductsInputPort = StreamProductsUseCase(productRepositoryPort)

    @Bean
    fun reserveStockInputPort(
        productRepositoryPort: ProductRepositoryPort,
        transactionPort: TransactionPort,
    ): ReserveStockInputPort = ReserveStockUseCase(productRepositoryPort, transactionPort)
}
