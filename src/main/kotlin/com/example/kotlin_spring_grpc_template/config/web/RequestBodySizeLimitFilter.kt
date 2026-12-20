package com.example.kotlin_spring_grpc_template.config.web

import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import tools.jackson.databind.ObjectMapper
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Instant

/**
 * Filtro HTTP para limitar o tamanho máximo do corpo das requisições (incluindo `Transfer-Encoding: chunked`).
 *
 * Previne esgotamento de memória/CPU com payloads JSON excessivos e responde em RFC 9457 (`413 Content Too Large`).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class RequestBodySizeLimitFilter(
    private val objectMapper: ObjectMapper,
    @param:Value("\${app.web.max-body-bytes:65536}")
    private val maxBodyBytes: Long = DEFAULT_MAX_BODY_BYTES,
) : OncePerRequestFilter() {

    init {
        require(maxBodyBytes > 0L) { "O limite máximo de corpo HTTP (app.web.max-body-bytes) deve ser positivo." }
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        if (request.contentLengthLong > maxBodyBytes) {
            log.warn(
                "Corpo HTTP rejeitado por tamanho excedido no header Content-Length: bytes={} limite={}",
                request.contentLengthLong,
                maxBodyBytes,
            )
            writePayloadTooLarge(request, response)
            return
        }

        val wrappedRequest = SizeLimitedRequestWrapper(request, maxBodyBytes)
        try {
            filterChain.doFilter(wrappedRequest, response)
        } catch (exception: RequestBodyTooLargeException) {
            log.warn("Corpo HTTP excedeu o limite durante leitura do stream: limite={}", exception.maxBodyBytes)
            if (!response.isCommitted) {
                writePayloadTooLarge(request, response)
            }
        }
    }

    private fun writePayloadTooLarge(request: HttpServletRequest, response: HttpServletResponse) {
        val status = HttpStatus.CONTENT_TOO_LARGE
        val problem = ProblemDetail.forStatusAndDetail(
            status,
            "O corpo da requisição excede o limite máximo permitido ($maxBodyBytes bytes).",
        ).apply {
            title = status.reasonPhrase
            type = URI.create("urn:problem:payload_too_large")
            runCatching { URI.create(request.requestURI) }.getOrNull()?.let { instance = it }
            setProperty("errorCode", "PAYLOAD_TOO_LARGE")
            setProperty("category", ErrorCategory.VALIDATION.name)
            setProperty("timestamp", Instant.now())
        }
        response.status = status.value()
        response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
        response.characterEncoding = StandardCharsets.UTF_8.name()
        objectMapper.writeValue(response.outputStream, problem)
    }

    class RequestBodyTooLargeException(val maxBodyBytes: Long) :
        IOException("O corpo da requisição excede o limite máximo permitido ($maxBodyBytes bytes).")

    private class SizeLimitedRequestWrapper(
        request: HttpServletRequest,
        private val maxBodyBytes: Long,
    ) : HttpServletRequestWrapper(request) {

        private var limitedInputStream: ServletInputStream? = null

        override fun getInputStream(): ServletInputStream {
            val existing = limitedInputStream
            if (existing != null) return existing
            val wrapped = CountingServletInputStream(super.getInputStream(), maxBodyBytes)
            limitedInputStream = wrapped
            return wrapped
        }

        override fun getReader(): BufferedReader {
            val charsetName = characterEncoding?.takeIf { it.isNotBlank() } ?: StandardCharsets.UTF_8.name()
            return BufferedReader(InputStreamReader(inputStream, charsetName))
        }
    }

    private class CountingServletInputStream(
        private val delegate: ServletInputStream,
        private val maxBodyBytes: Long,
    ) : ServletInputStream() {

        private var bytesRead: Long = 0L

        override fun read(): Int {
            val value = delegate.read()
            if (value != -1) {
                incrementAndCheck(1L)
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = delegate.read(b, off, len)
            if (count > 0) {
                incrementAndCheck(count.toLong())
            }
            return count
        }

        override fun skip(n: Long): Long {
            val skipped = delegate.skip(n)
            if (skipped > 0) {
                incrementAndCheck(skipped)
            }
            return skipped
        }

        override fun isFinished(): Boolean = delegate.isFinished

        override fun isReady(): Boolean = delegate.isReady

        override fun setReadListener(readListener: ReadListener?) {
            delegate.setReadListener(readListener)
        }

        private fun incrementAndCheck(delta: Long) {
            bytesRead += delta
            if (bytesRead > maxBodyBytes) {
                throw RequestBodyTooLargeException(maxBodyBytes)
            }
        }
    }

    private companion object {
        private const val DEFAULT_MAX_BODY_BYTES = 65_536L
        private val log = LoggerFactory.getLogger(RequestBodySizeLimitFilter::class.java)
    }
}
