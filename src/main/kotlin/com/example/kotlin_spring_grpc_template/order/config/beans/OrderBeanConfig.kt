package com.example.kotlin_spring_grpc_template.order.config.beans

import com.example.contracts.product.v1.ProductCatalogServiceGrpc
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.GetOrderInputPort
import com.example.kotlin_spring_grpc_template.order.application.ports.`in`.PlaceOrderInputPort
import com.example.kotlin_spring_grpc_template.order.application.ports.out.integration.ProductCatalogPort
import com.example.kotlin_spring_grpc_template.order.application.ports.out.repository.OrderRepositoryPort
import com.example.kotlin_spring_grpc_template.order.application.usecases.GetOrderUseCase
import com.example.kotlin_spring_grpc_template.order.application.usecases.PlaceOrderUseCase
import com.example.kotlin_spring_grpc_template.order.config.properties.OrderGrpcClientProperties
import com.example.kotlin_spring_grpc_template.order.driven.grpc.adapters.ProductCatalogGrpcAdapter
import com.example.kotlin_spring_grpc_template.order.driven.postgres.adapters.OrderPostgresAdapter
import com.example.kotlin_spring_grpc_template.order.driven.postgres.repositories.OrderJpaRepository
import com.example.kotlin_spring_grpc_template.shared.application.ports.out.TransactionPort
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.grpc.client.GrpcChannelFactory

/**
 * Wiring do módulo `order`.
 *
 * Fonte oficial (Spring gRPC Client): https://docs.spring.io/spring-grpc/reference/client.html
 * O canal nomeado ("product-catalog") é resolvido via `spring.grpc.client.channel.product-catalog.target`
 * em runtime, e automaticamente roteado para o servidor in-process em testes com `@AutoConfigureTestGrpcTransport`.
 * O `CircuitBreaker` nomeado com o mesmo `channelName` ("product-catalog") envolve o adaptador cliente gRPC.
 */
@Configuration
class OrderBeanConfig {

    @Bean
    fun productCatalogBlockingStub(
        channels: GrpcChannelFactory,
        properties: OrderGrpcClientProperties,
    ): ProductCatalogServiceGrpc.ProductCatalogServiceBlockingStub =
        ProductCatalogServiceGrpc.newBlockingStub(channels.createChannel(properties.channelName))

    @Bean
    fun productCatalogPort(
        blockingStub: ProductCatalogServiceGrpc.ProductCatalogServiceBlockingStub,
        properties: OrderGrpcClientProperties,
        circuitBreakerFactory: CircuitBreakerFactory<*, *>,
    ): ProductCatalogPort = ProductCatalogGrpcAdapter(
        blockingStub = blockingStub,
        deadlineMs = properties.deadlineMs,
        circuitBreaker = circuitBreakerFactory.create(properties.channelName),
    )

    @Bean
    fun orderRepositoryPort(jpaRepository: OrderJpaRepository): OrderRepositoryPort =
        OrderPostgresAdapter(jpaRepository)

    @Bean
    fun placeOrderInputPort(
        productCatalogPort: ProductCatalogPort,
        orderRepositoryPort: OrderRepositoryPort,
        transactionPort: TransactionPort,
    ): PlaceOrderInputPort = PlaceOrderUseCase(productCatalogPort, orderRepositoryPort, transactionPort)

    @Bean
    fun getOrderInputPort(
        orderRepositoryPort: OrderRepositoryPort,
    ): GetOrderInputPort = GetOrderUseCase(orderRepositoryPort)
}
