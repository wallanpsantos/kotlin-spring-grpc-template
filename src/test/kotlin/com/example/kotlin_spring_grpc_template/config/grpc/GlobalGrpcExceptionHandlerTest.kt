package com.example.kotlin_spring_grpc_template.config.grpc

import com.example.kotlin_spring_grpc_template.shared.domain.DomainException
import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import io.grpc.Metadata
import io.grpc.Status
import org.junit.jupiter.api.Test
import org.springframework.dao.OptimisticLockingFailureException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GlobalGrpcExceptionHandlerTest {

    private val handler = GlobalGrpcExceptionHandler()

    @Test
    fun `deve mapear todas as categorias de DomainException para Status gRPC e trailers Metadata`() {
        val expectedMappings = listOf(
            ErrorCategory.NOT_FOUND to Status.Code.NOT_FOUND,
            ErrorCategory.CONFLICT to Status.Code.ALREADY_EXISTS,
            ErrorCategory.BUSINESS_RULE to Status.Code.FAILED_PRECONDITION,
            ErrorCategory.VALIDATION to Status.Code.INVALID_ARGUMENT,
            ErrorCategory.UNAUTHORIZED to Status.Code.UNAUTHENTICATED,
            ErrorCategory.FORBIDDEN to Status.Code.PERMISSION_DENIED,
            ErrorCategory.EXTERNAL_DEPENDENCY to Status.Code.UNAVAILABLE,
        )

        expectedMappings.forEach { (category, expectedStatus) ->
            val domainException = object : DomainException(
                code = "TEST_${category.name}",
                category = category,
                message = "Falha de teste para ${category.name}.",
            ) {}

            val statusException = handler.handleException(domainException)

            assertEquals(expectedStatus, statusException.status.code)
            assertEquals("TEST_${category.name}", statusException.trailers?.get(ERROR_CODE_KEY))
            assertEquals(category.name, statusException.trailers?.get(ERROR_CATEGORY_KEY))
        }
    }

    @Test
    fun `deve sanitizar e limitar descricao de IllegalArgumentException incluindo mensagem nula`() {
        val nullMessageResult = handler.handleException(IllegalArgumentException(null as String?))
        assertEquals(Status.Code.INVALID_ARGUMENT, nullMessageResult.status.code)
        assertEquals("Argumento inválido informado na chamada gRPC.", nullMessageResult.status.description)

        val oversized = "Erro\r\nforjado " + "X".repeat(800)
        val sanitizedResult = handler.handleException(IllegalArgumentException(oversized))
        val description = sanitizedResult.status.description.orEmpty()

        assertEquals(Status.Code.INVALID_ARGUMENT, sanitizedResult.status.code)
        assertFalse(description.contains("\r"))
        assertFalse(description.contains("\n"))
        assertTrue(description.endsWith("..."))
        assertTrue(description.length <= 515)

        val leadingControlsResult = handler.handleException(IllegalArgumentException("\n".repeat(220) + "mensagem-real"))
        assertEquals("mensagem-real", leadingControlsResult.status.description)
    }

    @Test
    fun `deve preservar StatusException e StatusRuntimeException sem converter em INTERNAL`() {
        val trailers = Metadata().apply {
            put(ERROR_CODE_KEY, "CUSTOM_CANCEL")
        }
        val statusEx = Status.CANCELLED.withDescription("Cancelado\npelo cliente").asException(trailers)
        val statusRuntimeEx = Status.CANCELLED.withDescription("Stream interrompido").asRuntimeException(trailers)

        val handledStatusEx = handler.handleException(statusEx)
        val handledRuntimeEx = handler.handleException(statusRuntimeEx)

        assertEquals(Status.Code.CANCELLED, handledStatusEx.status.code)
        assertFalse(handledStatusEx.status.description.orEmpty().contains("\n"))
        assertEquals("CUSTOM_CANCEL", handledStatusEx.trailers?.get(ERROR_CODE_KEY))

        assertEquals(Status.Code.CANCELLED, handledRuntimeEx.status.code)
        assertEquals("Stream interrompido", handledRuntimeEx.status.description)
        assertEquals("CUSTOM_CANCEL", handledRuntimeEx.trailers?.get(ERROR_CODE_KEY))
    }

    @Test
    fun `deve mapear OptimisticLockingFailureException para ABORTED e erro inesperado para INTERNAL seguro`() {
        val aborted = handler.handleException(OptimisticLockingFailureException("versao divergente"))
        assertEquals(Status.Code.ABORTED, aborted.status.code)

        val internal = handler.handleException(IllegalStateException("segredo-banco-interno"))
        assertEquals(Status.Code.INTERNAL, internal.status.code)
        assertFalse(internal.status.description.orEmpty().contains("segredo-banco-interno"))
    }

    private companion object {
        private val ERROR_CODE_KEY: Metadata.Key<String> =
            Metadata.Key.of("error-code", Metadata.ASCII_STRING_MARSHALLER)
        private val ERROR_CATEGORY_KEY: Metadata.Key<String> =
            Metadata.Key.of("error-category", Metadata.ASCII_STRING_MARSHALLER)
    }
}
