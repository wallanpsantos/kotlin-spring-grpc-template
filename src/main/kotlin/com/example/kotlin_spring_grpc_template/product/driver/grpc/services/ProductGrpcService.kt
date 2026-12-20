package com.example.kotlin_spring_grpc_template.product.driver.grpc.services

import com.example.contracts.product.v1.CreateProductGrpcRequest
import com.example.contracts.product.v1.GetProductGrpcRequest
import com.example.contracts.product.v1.ProductCatalogServiceGrpc
import com.example.contracts.product.v1.ProductGrpcResponse
import com.example.contracts.product.v1.ReserveStockGrpcRequest
import com.example.contracts.product.v1.StreamProductsGrpcRequest
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.CreateProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.GetProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.ReserveStockInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.StreamProductsInputPort
import com.example.kotlin_spring_grpc_template.product.driver.grpc.mappers.toCommand
import com.example.kotlin_spring_grpc_template.product.driver.grpc.mappers.toGrpcResponse
import com.example.kotlin_spring_grpc_template.product.driver.grpc.mappers.toQuery
import io.grpc.Context
import io.grpc.stub.StreamObserver
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * Driving Adapter gRPC (Servidor) do módulo `product`.
 *
 * Fontes oficiais:
 * - Spring gRPC Server: https://docs.spring.io/spring-grpc/reference/server.html
 * - gRPC Java Basics: https://grpc.io/docs/languages/java/basics/
 *
 * Notas didáticas:
 * 1. Ao anotar uma subclasse de `ImplBase` (que implementa `io.grpc.BindableService`) com `@Service`,
 *    o Spring Boot 4.2 registra automaticamente o serviço no servidor gRPC (porta 9090 por padrão).
 * 2. Toda resposta em gRPC Java é entregue via `StreamObserver<T>`:
 *    - Em chamadas **Unary**, chamamos `onNext(resposta)` uma única vez seguido de `onCompleted()`.
 *    - Em chamadas **Server-Streaming**, chamamos `onNext(item)` várias vezes no mesmo stream HTTP/2
 *      e finalizamos com `onCompleted()`.
 * 3. Exceções lançadas pelos casos de uso (`DomainException`) ou validação de borda (`IllegalArgumentException`)
 *    não precisam de `try/catch` manual aqui: o interceptor nativo do Spring gRPC as encaminha ao
 *    `GlobalGrpcExceptionHandler`, que as traduz para `io.grpc.Status` + trailers `Metadata`.
 */
@Service
class ProductGrpcService(
    private val createProductInputPort: CreateProductInputPort,
    private val getProductInputPort: GetProductInputPort,
    private val streamProductsInputPort: StreamProductsInputPort,
    private val reserveStockInputPort: ReserveStockInputPort,
) : ProductCatalogServiceGrpc.ProductCatalogServiceImplBase() {

    override fun createProduct(
        request: CreateProductGrpcRequest,
        responseObserver: StreamObserver<ProductGrpcResponse>,
    ) {
        val created = createProductInputPort.execute(request.toCommand())
        log.info("Produto criado via gRPC Unary CreateProduct: productId={} sku={}", created.id, created.sku)
        responseObserver.onNext(created.toGrpcResponse())
        responseObserver.onCompleted()
    }

    override fun getProduct(
        request: GetProductGrpcRequest,
        responseObserver: StreamObserver<ProductGrpcResponse>,
    ) {
        val query = request.toQuery()
        log.info("Recebida chamada gRPC Unary GetProduct: productId={}", query.productId)
        val product = getProductInputPort.execute(query)
        responseObserver.onNext(product.toGrpcResponse())
        responseObserver.onCompleted()
    }

    override fun reserveStock(
        request: ReserveStockGrpcRequest,
        responseObserver: StreamObserver<ProductGrpcResponse>,
    ) {
        val command = request.toCommand()
        log.info(
            "Recebida chamada gRPC Unary ReserveStock: productId={} quantity={}",
            command.productId,
            command.quantity,
        )
        val updated = reserveStockInputPort.execute(command)
        responseObserver.onNext(updated.toGrpcResponse())
        responseObserver.onCompleted()
    }

    override fun streamProducts(
        request: StreamProductsGrpcRequest,
        responseObserver: StreamObserver<ProductGrpcResponse>,
    ) {
        val query = request.toQuery()
        log.info(
            "Recebida chamada gRPC Server-Streaming StreamProducts: categoryFilter={} maxResults={}",
            query.category ?: "ALL",
            query.maxResults,
        )
        if (Context.current().isCancelled) {
            log.info("StreamProducts cancelado pelo cliente antes da consulta.")
            return
        }
        val products = streamProductsInputPort.execute(query)
        for (product in products) {
            if (Context.current().isCancelled) {
                log.info("StreamProducts cancelado pelo cliente antes da conclusão do envio.")
                return
            }
            responseObserver.onNext(product.toGrpcResponse())
        }
        if (!Context.current().isCancelled) {
            responseObserver.onCompleted()
        }
    }

    private companion object {
        private val log = LoggerFactory.getLogger(ProductGrpcService::class.java)
    }
}
