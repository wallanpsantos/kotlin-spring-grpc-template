package com.example.kotlin_spring_grpc_template.config.web

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import org.slf4j.LoggerFactory
import org.springframework.beans.TypeMismatchException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.ErrorResponse
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.context.request.WebRequest
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import java.net.URI
import java.time.Instant

/**
 * Tradutor global de exceções para respostas HTTP padronizadas em RFC 9457 (ProblemDetail).
 * Depende apenas de `shared/domain`, mantendo total isolamento dos módulos de negócio.
 */
@RestControllerAdvice
class GlobalExceptionHandler : ResponseEntityExceptionHandler() {

    @ExceptionHandler(DomainException::class)
    fun handleDomainException(exception: DomainException): ProblemDetail {
        val status = mapCategoryToHttpStatus(exception.category)
        log.warn(
            "Erro de domínio traduzido para HTTP {}: codigo={} mensagem={}",
            status.value(),
            exception.code,
            sanitizeForLog(exception.message, MAX_LOG_LENGTH),
        )

        return ProblemDetail.forStatusAndDetail(status, exception.message).apply {
            title = status.reasonPhrase
            type = URI.create("urn:problem:${exception.code.lowercase()}")
            setProperty("errorCode", exception.code)
            setProperty("category", exception.category.name)
            setProperty("timestamp", Instant.now())
        }
    }

    override fun handleMethodArgumentNotValid(
        ex: MethodArgumentNotValidException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val fieldErrors = ex.bindingResult.fieldErrors
            .groupBy({ it.field }, { it.defaultMessage ?: "Valor inválido." })
            .mapValues { (_, messages) -> messages.distinct().sorted().joinToString("; ") }

        val problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST,
            "Os dados enviados contêm erros de validação.",
        ).apply {
            title = "Erro de validação"
            type = URI.create("urn:problem:validation_error")
            setRequestInstance(request)
            setProperty("errorCode", "VALIDATION_ERROR")
            setProperty("category", ErrorCategory.VALIDATION.name)
            setProperty("fields", fieldErrors)
            setProperty("timestamp", Instant.now())
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .headers(headers)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem)
    }

    override fun handleTypeMismatch(
        ex: TypeMismatchException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val parameterName = (ex as? MethodArgumentTypeMismatchException)?.name ?: ex.propertyName ?: "desconhecido"
        log.warn(
            "Tipo de parâmetro inválido recebido em requisição HTTP: parametro={}",
            sanitizeForLog(parameterName, 64),
        )
        val problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST,
            "Parâmetro '$parameterName' informado em formato inválido.",
        ).apply {
            title = "Parâmetro inválido"
            type = URI.create("urn:problem:invalid_parameter")
            setRequestInstance(request)
            setProperty("errorCode", "INVALID_PARAMETER")
            setProperty("category", ErrorCategory.VALIDATION.name)
            setProperty("timestamp", Instant.now())
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .headers(headers)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem)
    }

    override fun handleHttpMessageNotReadable(
        ex: HttpMessageNotReadableException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val bodyTooLarge = generateSequence<Throwable>(ex) { it.cause }
            .filterIsInstance<RequestBodySizeLimitFilter.RequestBodyTooLargeException>()
            .firstOrNull()
        if (bodyTooLarge != null) {
            val payloadTooLarge = HttpStatus.CONTENT_TOO_LARGE
            val problem = ProblemDetail.forStatusAndDetail(
                payloadTooLarge,
                "O corpo da requisição excede o limite máximo permitido (${bodyTooLarge.maxBodyBytes} bytes).",
            ).apply {
                title = payloadTooLarge.reasonPhrase
                type = URI.create("urn:problem:payload_too_large")
                setRequestInstance(request)
                setProperty("errorCode", "PAYLOAD_TOO_LARGE")
                setProperty("category", ErrorCategory.VALIDATION.name)
                setProperty("timestamp", Instant.now())
            }
            return ResponseEntity.status(payloadTooLarge)
                .headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem)
        }

        log.warn("Falha ao ler corpo JSON da requisição HTTP: {}", sanitizeForLog(ex.message, MAX_LOG_LENGTH))
        val problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST,
            "Corpo da requisição inválido ou JSON malformado.",
        ).apply {
            title = "Requisição malformada"
            type = URI.create("urn:problem:malformed_request")
            setRequestInstance(request)
            setProperty("errorCode", "MALFORMED_REQUEST")
            setProperty("category", ErrorCategory.VALIDATION.name)
            setProperty("timestamp", Instant.now())
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .headers(headers)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem)
    }

    override fun handleMissingServletRequestParameter(
        ex: MissingServletRequestParameterException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST,
            "Parâmetro obrigatório '${ex.parameterName}' ausente.",
        ).apply {
            title = "Parâmetro ausente"
            type = URI.create("urn:problem:missing_parameter")
            setRequestInstance(request)
            setProperty("errorCode", "MISSING_PARAMETER")
            setProperty("category", ErrorCategory.VALIDATION.name)
            setProperty("timestamp", Instant.now())
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .headers(headers)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem)
    }

    @ExceptionHandler(IllegalArgumentException::class)
    fun handleIllegalArgument(exception: IllegalArgumentException): ProblemDetail {
        val safeMessage = sanitizeForLog(exception.message, MAX_CLIENT_MESSAGE_LENGTH)
            .ifBlank { "Parâmetro inválido informado na requisição." }
        log.warn("Argumento inválido em requisição HTTP: {}", sanitizeForLog(exception.message, MAX_LOG_LENGTH))
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, safeMessage).apply {
            title = "Parâmetro inválido"
            type = URI.create("urn:problem:invalid_argument")
            setProperty("errorCode", "INVALID_ARGUMENT")
            setProperty("category", ErrorCategory.VALIDATION.name)
            setProperty("timestamp", Instant.now())
        }
    }

    @ExceptionHandler(OptimisticLockingFailureException::class)
    fun handleOptimisticLocking(exception: OptimisticLockingFailureException): ProblemDetail {
        log.warn(
            "Conflito de concorrência otimista em requisição HTTP: {}",
            sanitizeForLog(exception.message, MAX_LOG_LENGTH),
        )
        return ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT,
            "Conflito de concorrência ao atualizar o recurso. Tente novamente.",
        ).apply {
            title = "Conflito de concorrência"
            type = URI.create("urn:problem:optimistic_locking_conflict")
            setProperty("errorCode", "CONCURRENCY_CONFLICT")
            setProperty("category", ErrorCategory.CONFLICT.name)
            setProperty("timestamp", Instant.now())
        }
    }

    override fun handleExceptionInternal(
        ex: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val response = super.handleExceptionInternal(ex, body, headers, statusCode, request)
        val problem = response?.body as? ProblemDetail
        if (problem != null && problem.properties?.containsKey("timestamp") != true) {
            problem.setProperty("timestamp", Instant.now())
        }
        return response
    }

    @ExceptionHandler(Exception::class)
    fun handleUnexpectedException(exception: Exception, request: WebRequest): ResponseEntity<ProblemDetail> {
        if (exception is ErrorResponse) {
            val problem = exception.body.apply {
                setRequestInstance(request)
                if (properties?.containsKey("timestamp") != true) {
                    setProperty("timestamp", Instant.now())
                }
            }
            return ResponseEntity.status(exception.statusCode)
                .headers(exception.headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem)
        }

        log.error("Erro interno inesperado ao processar requisição HTTP.", exception)
        val status = HttpStatus.INTERNAL_SERVER_ERROR
        val problem = ProblemDetail.forStatusAndDetail(
            status,
            "Erro interno inesperado ao processar a requisição.",
        ).apply {
            title = status.reasonPhrase
            type = URI.create("urn:problem:internal_error")
            setRequestInstance(request)
            setProperty("errorCode", "INTERNAL_ERROR")
            setProperty("timestamp", Instant.now())
        }
        return ResponseEntity.status(status)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem)
    }

    private fun ProblemDetail.setRequestInstance(request: WebRequest) {
        val uri = (request as? ServletWebRequest)?.request?.requestURI ?: return
        runCatching { URI.create(uri) }.getOrNull()?.let { instance = it }
    }

    private fun mapCategoryToHttpStatus(category: ErrorCategory): HttpStatus =
        when (category) {
            ErrorCategory.NOT_FOUND -> HttpStatus.NOT_FOUND
            ErrorCategory.CONFLICT -> HttpStatus.CONFLICT
            ErrorCategory.BUSINESS_RULE -> HttpStatus.UNPROCESSABLE_CONTENT
            ErrorCategory.VALIDATION -> HttpStatus.BAD_REQUEST
            ErrorCategory.UNAUTHORIZED -> HttpStatus.UNAUTHORIZED
            ErrorCategory.FORBIDDEN -> HttpStatus.FORBIDDEN
            ErrorCategory.EXTERNAL_DEPENDENCY -> HttpStatus.SERVICE_UNAVAILABLE
        }

    private companion object {
        private const val MAX_LOG_LENGTH = 200
        private const val MAX_CLIENT_MESSAGE_LENGTH = 256
        private val log = LoggerFactory.getLogger(GlobalExceptionHandler::class.java)

        private fun sanitizeForLog(value: String?, maxLength: Int): String {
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
