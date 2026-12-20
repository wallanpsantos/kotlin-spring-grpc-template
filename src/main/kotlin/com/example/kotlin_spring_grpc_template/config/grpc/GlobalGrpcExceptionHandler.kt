package com.example.kotlin_spring_grpc_template.config.grpc

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import io.grpc.Metadata
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.StatusRuntimeException
import org.slf4j.LoggerFactory
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.grpc.server.exception.GrpcExceptionHandler
import org.springframework.stereotype.Component

/**
 * Tradutor global de exceções para chamadas gRPC no servidor.
 *
 * Fonte oficial: https://docs.spring.io/spring-grpc/reference/server.html
 * No Spring gRPC, qualquer bean do tipo `GrpcExceptionHandler` é descoberto pela autoconfiguração
 * e intercepta exceções lançadas pelos serviços `BindableService`, convertendo-as em `StatusException`
 * acompanhada de trailers `Metadata` (equivalente gRPC ao `ProblemDetail` no REST).
 */
@Component
class GlobalGrpcExceptionHandler : GrpcExceptionHandler {

    override fun handleException(exception: Throwable): StatusException {
        return when (exception) {
            is DomainException -> translateDomainException(exception)
            is IllegalArgumentException -> {
                val safeLog = sanitize(exception.message, MAX_LOG_LENGTH)
                val safeDescription = sanitize(exception.message, MAX_DESCRIPTION_LENGTH)
                    .ifBlank { "Argumento inválido informado na chamada gRPC." }
                log.warn("Argumento inválido em chamada gRPC: {}", safeLog)
                Status.INVALID_ARGUMENT
                    .withDescription(safeDescription)
                    .asException()
            }

            is OptimisticLockingFailureException -> {
                log.warn(
                    "Conflito de concorrência otimista em chamada gRPC: {}",
                    sanitize(exception.message, MAX_LOG_LENGTH),
                )
                Status.ABORTED
                    .withDescription("Conflito de concorrência detectado ao atualizar o recurso. Tente novamente.")
                    .asException()
            }

            is StatusException -> handleExplicitGrpcStatus(exception.status, exception.trailers)

            is StatusRuntimeException -> handleExplicitGrpcStatus(exception.status, exception.trailers)

            else -> {
                log.error("Erro interno inesperado ao processar chamada gRPC.", exception)
                Status.INTERNAL
                    .withDescription("Erro interno inesperado ao processar a chamada gRPC.")
                    .asException()
            }
        }
    }

    private fun handleExplicitGrpcStatus(status: Status, trailers: Metadata?): StatusException {
        val safeDescription = sanitize(status.description, MAX_DESCRIPTION_LENGTH)
        log.warn(
            "Chamada gRPC encerrada com status explícito {}: {}",
            status.code,
            sanitize(status.description, MAX_LOG_LENGTH),
        )
        val normalizedStatus = if (safeDescription.isNotBlank()) {
            status.withDescription(safeDescription)
        } else {
            status
        }
        return normalizedStatus.asException(trailers)
    }

    private fun translateDomainException(exception: DomainException): StatusException {
        val status = when (exception.category) {
            ErrorCategory.NOT_FOUND -> Status.NOT_FOUND
            ErrorCategory.CONFLICT -> Status.ALREADY_EXISTS
            ErrorCategory.BUSINESS_RULE -> Status.FAILED_PRECONDITION
            ErrorCategory.VALIDATION -> Status.INVALID_ARGUMENT
            ErrorCategory.UNAUTHORIZED -> Status.UNAUTHENTICATED
            ErrorCategory.FORBIDDEN -> Status.PERMISSION_DENIED
            ErrorCategory.EXTERNAL_DEPENDENCY -> Status.UNAVAILABLE
        }
        val trailers = Metadata().apply {
            put(ERROR_CODE_KEY, exception.code)
            put(ERROR_CATEGORY_KEY, exception.category.name)
        }
        val safeDescription = sanitize(exception.message, MAX_DESCRIPTION_LENGTH)
        log.warn(
            "Erro de domínio traduzido para gRPC {}: codigo={} mensagem={}",
            status.code,
            exception.code,
            sanitize(exception.message, MAX_LOG_LENGTH),
        )
        return status.withDescription(safeDescription).asException(trailers)
    }

    private companion object {
        private const val MAX_DESCRIPTION_LENGTH = 512
        private const val MAX_LOG_LENGTH = 200
        private val log = LoggerFactory.getLogger(GlobalGrpcExceptionHandler::class.java)
        private val ERROR_CODE_KEY: Metadata.Key<String> =
            Metadata.Key.of("error-code", Metadata.ASCII_STRING_MARSHALLER)
        private val ERROR_CATEGORY_KEY: Metadata.Key<String> =
            Metadata.Key.of("error-category", Metadata.ASCII_STRING_MARSHALLER)

        private fun sanitize(value: String?, maxLength: Int): String {
            if (value.isNullOrEmpty()) return ""
            val sb = StringBuilder(minOf(value.length, maxLength))
            var truncated = false
            for (ch in value) {
                val normalized = if (ch.isISOControl()) ' ' else ch
                if (sb.isEmpty() && normalized.isWhitespace()) continue
                if (sb.length >= maxLength) {
                    if (!normalized.isWhitespace()) {
                        truncated = true
                        break
                    }
                    continue
                }
                sb.append(normalized)
            }
            val result = sb.toString().trimEnd()
            return if (truncated) "$result..." else result
        }
    }
}
