package com.example.kotlin_spring_grpc_template.order.driven.grpc.adapters

import com.example.contracts.product.v1.ProductCatalogServiceGrpc
import com.example.contracts.product.v1.ReserveStockGrpcRequest
import com.example.kotlin_spring_grpc_template.order.application.ports.out.integration.ProductCatalogPort
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.CatalogServiceUnavailableException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderCatalogProductNotFoundException
import com.example.kotlin_spring_grpc_template.order.domain.exceptions.OrderInsufficientStockException
import com.example.kotlin_spring_grpc_template.order.domain.valueobjects.CatalogProductSnapshot
import com.example.kotlin_spring_grpc_template.order.driven.grpc.mappers.toCatalogSnapshot
import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.grpc.Status
import io.grpc.StatusRuntimeException
import org.slf4j.LoggerFactory
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Driven Adapter gRPC (Cliente) que implementa `ProductCatalogPort` do módulo `order`.
 *
 * Fonte oficial: https://docs.spring.io/spring-grpc/reference/client.html
 *
 * Notas didáticas:
 * 1. O `BlockingStub` é injetado pronto pelo `OrderBeanConfig` (via `GrpcChannelFactory`),
 *    mantendo este adaptador desacoplado de `config/properties`.
 * 2. Sempre aplicamos um prazo máximo explícito (`withDeadlineAfter`) por chamada RPC,
 *    evitando que uma falha remota prenda indefinidamente a thread chamadora.
 * 3. O `CircuitBreaker` opcional (Spring Cloud CircuitBreaker + Resilience4j) protege falhas de
 *    infraestrutura (*fail-fast* quando o circuito abre), executando na mesma Virtual Thread
 *    (`disable-thread-pool: true` e `disable-time-limiter: true`) e ignorando erros de negócio.
 * 4. Toda `StatusRuntimeException` é traduzida na fronteira para exceções de domínio de `order`,
 *    impedindo que detalhes do protocolo gRPC vazem para o core.
 */
class ProductCatalogGrpcAdapter(
    private val blockingStub: ProductCatalogServiceGrpc.ProductCatalogServiceBlockingStub,
    private val deadlineMs: Long,
    private val circuitBreaker: CircuitBreaker? = null,
) : ProductCatalogPort {

    init {
        require(deadlineMs in 1L..MAX_DEADLINE_MS) {
            "O deadline do cliente gRPC deve estar entre 1ms e ${MAX_DEADLINE_MS}ms."
        }
    }

    override fun reserveStock(productId: UUID, quantity: Int): CatalogProductSnapshot {
        if (circuitBreaker == null) {
            return executeReserveStock(productId, quantity)
        }

        return circuitBreaker.run(
            { executeReserveStock(productId, quantity) },
            { throwable -> handleCircuitBreakerFailure(productId, throwable) },
        )
    }

    private fun executeReserveStock(productId: UUID, quantity: Int): CatalogProductSnapshot {
        val request = ReserveStockGrpcRequest.newBuilder()
            .setProductId(productId.toString())
            .setQuantity(quantity)
            .build()

        val response = try {
            log.info(
                "Enviando chamada gRPC ReserveStock ao catálogo: productId={} quantity={} deadlineMs={}",
                productId,
                quantity,
                deadlineMs,
            )
            blockingStub
                .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
                .reserveStock(request)
        } catch (exception: StatusRuntimeException) {
            throw translateGrpcException(productId, exception)
        }

        val snapshot = try {
            response.toCatalogSnapshot(productId)
        } catch (exception: IllegalArgumentException) {
            log.error(
                "Resposta inválida recebida do catálogo via gRPC para productId={}: {}",
                productId,
                sanitizeRemoteDescription(exception.message),
            )
            throw CatalogServiceUnavailableException(
                message = "Resposta inválida recebida do serviço de catálogo via gRPC.",
                cause = exception,
            )
        }

        if (quantity > 0 && snapshot.unitPrice.amountInCents > Long.MAX_VALUE / quantity.toLong()) {
            log.error(
                "Preço unitário fora dos limites recebido do catálogo via gRPC para productId={}: amountInCents={} quantity={}",
                productId,
                snapshot.unitPrice.amountInCents,
                quantity,
            )
            throw CatalogServiceUnavailableException(
                message = "Preço unitário inválido retornado pelo serviço de catálogo via gRPC.",
            )
        }

        return snapshot
    }

    private fun handleCircuitBreakerFailure(
        productId: UUID,
        throwable: Throwable?,
    ): CatalogProductSnapshot =
        when (throwable) {
            is CallNotPermittedException -> {
                log.warn(
                    "Circuito aberto ao consultar catálogo via gRPC para productId={}: {}",
                    productId,
                    sanitizeRemoteDescription(throwable.message),
                )
                throw CatalogServiceUnavailableException(
                    message = "Serviço de catálogo temporariamente indisponível (circuito aberto).",
                    cause = throwable,
                )
            }

            is DomainException -> throw throwable
            is IllegalArgumentException -> throw throwable
            is Error -> throw throwable
            else -> {
                log.error(
                    "Falha inesperada protegida pelo Circuit Breaker ao reservar estoque para productId={}: {}",
                    productId,
                    sanitizeRemoteDescription(throwable?.message),
                )
                throw CatalogServiceUnavailableException(
                    message = "Serviço de catálogo temporariamente indisponível via gRPC.",
                    cause = throwable,
                )
            }
        }

    private fun translateGrpcException(
        productId: UUID,
        exception: StatusRuntimeException,
    ): RuntimeException {
        val code = exception.status.code
        val description = sanitizeRemoteDescription(exception.status.description)
        log.warn("Falha recebida do serviço de catálogo via gRPC: status={} descricao={}", code, description)

        return when (code) {
            Status.Code.NOT_FOUND -> OrderCatalogProductNotFoundException(productId, description)
            Status.Code.FAILED_PRECONDITION -> OrderInsufficientStockException(productId, description)
            Status.Code.INVALID_ARGUMENT ->
                IllegalArgumentException(description ?: "Dados inválidos enviados ao catálogo via gRPC.", exception)

            Status.Code.DEADLINE_EXCEEDED ->
                CatalogServiceUnavailableException(
                    message = "Tempo limite excedido (${deadlineMs}ms) ao reservar estoque no catálogo via gRPC.",
                    cause = exception,
                )

            else ->
                CatalogServiceUnavailableException(
                    message = "Serviço de catálogo indisponível via gRPC (status=$code).",
                    cause = exception,
                )
        }
    }

    private companion object {
        private const val MAX_DEADLINE_MS = 30_000L
        private const val MAX_REMOTE_DESCRIPTION_LENGTH = 200
        private val log = LoggerFactory.getLogger(ProductCatalogGrpcAdapter::class.java)

        private fun sanitizeRemoteDescription(raw: String?): String? {
            if (raw.isNullOrEmpty()) return null
            val sb = StringBuilder(minOf(raw.length, MAX_REMOTE_DESCRIPTION_LENGTH))
            var truncated = false
            for (ch in raw) {
                val normalized = if (ch.isISOControl()) ' ' else ch
                if (sb.isEmpty() && normalized.isWhitespace()) continue
                if (sb.length >= MAX_REMOTE_DESCRIPTION_LENGTH) {
                    if (!normalized.isWhitespace()) {
                        truncated = true
                        break
                    }
                    continue
                }
                sb.append(normalized)
            }
            val result = sb.toString().trimEnd()
            if (result.isEmpty()) return null
            return if (truncated) "$result..." else result
        }
    }
}
