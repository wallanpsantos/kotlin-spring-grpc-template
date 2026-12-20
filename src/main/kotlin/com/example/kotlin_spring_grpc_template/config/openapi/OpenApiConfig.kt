package com.example.kotlin_spring_grpc_template.config.openapi

import com.example.kotlin_spring_grpc_template.shared.domain.ErrorCategory
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.media.DateTimeSchema
import io.swagger.v3.oas.models.media.MapSchema
import io.swagger.v3.oas.models.media.StringSchema
import io.swagger.v3.oas.models.servers.Server
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Metadados globais do OpenAPI/Swagger e enriquecimento do schema RFC 9457 (`ProblemDetail`).
 *
 * Vive em `config/` e só depende de `shared`; tags e contratos de cada endpoint ficam nas interfaces `*OpenApi`
 * de cada módulo de negócio (ADR-005), mantendo `config/` desacoplado dos exemplos.
 */
@Configuration
class OpenApiConfig {

    @Bean
    fun customOpenAPI(): OpenAPI =
        OpenAPI()
            .info(
                Info()
                    .title("Kotlin Spring gRPC Template — Arquitetura Hexagonal")
                    .version("1.0.0")
                    .description(
                        "Template reutilizável em Kotlin e Spring Boot 4.2 demonstrando gRPC Server (Unary e Server-Streaming), " +
                                "gRPC Client com deadline e endpoints REST lado a lado sobre o mesmo Core Hexagonal.",
                    ),
            )
            .servers(
                listOf(
                    Server()
                        .url("/")
                        .description("Servidor HTTP atual"),
                ),
            )

    @Bean
    fun problemDetailSchemaCustomizer(): OpenApiCustomizer = OpenApiCustomizer { openApi ->
        val problemDetailSchema = openApi.components?.schemas?.get("ProblemDetail") ?: return@OpenApiCustomizer

        problemDetailSchema.description =
            "Resposta padrão de erro em formato RFC 9457 (Problem Details for HTTP APIs), enriquecida pelo GlobalExceptionHandler."
        // O `ProblemDetail` serializa as extensões (`errorCode`, `category`...) na raiz do JSON, não sob uma chave
        // `properties`. A remoção é defensiva, caso a introspecção de `getProperties()` publique esse campo; o teste de
        // integração garante que ele não aparece no documento.
        problemDetailSchema.properties?.remove("properties")

        problemDetailSchema.addProperty(
            "errorCode",
            StringSchema()
                .description("Código estável de erro de domínio ou validação.")
                .example("PRODUCT_NOT_FOUND"),
        )
        problemDetailSchema.addProperty(
            "category",
            StringSchema()
                .description("Categoria pura do erro de domínio (ErrorCategory).")
                ._enum(ErrorCategory.entries.map { it.name })
                .example("NOT_FOUND"),
        )
        problemDetailSchema.addProperty(
            "timestamp",
            DateTimeSchema()
                .description("Instante UTC em que o erro foi gerado.")
                .example("2026-12-13T06:30:00Z"),
        )
        problemDetailSchema.addProperty(
            "fields",
            MapSchema()
                .additionalProperties(StringSchema())
                .description("Mapa de mensagens de validação por campo (presente em erros HTTP 400 de Bean Validation)."),
        )
    }
}
