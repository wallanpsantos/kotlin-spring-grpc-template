package com.example.kotlin_spring_grpc_template.product.driver.web.dto.response

import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant
import java.util.UUID

/**
 * Representação HTTP de um produto. Valores monetários trafegam em centavos (ver ADR-002), nunca como decimal.
 */
@Schema(description = "Representação de um produto cadastrado no catálogo.")
data class ProductWebResponse(
    @field:Schema(
        description = "Identificador único (UUID) do produto.",
        example = "550e8400-e29b-41d4-a716-446655440000",
    )
    val id: UUID,

    @field:Schema(
        description = "Código SKU único do produto.",
        example = "WEB-GRPC-01",
    )
    val sku: String,

    @field:Schema(
        description = "Nome comercial do produto.",
        example = "Livro Spring gRPC",
    )
    val name: String,

    @field:Schema(
        description = "Categoria do produto.",
        example = "BOOKS",
        allowableValues = ["ELECTRONICS", "BOOKS", "HOME", "OTHER"],
    )
    val category: String,

    @field:Schema(
        description = "Preço unitário em centavos.",
        example = "11900",
    )
    val priceInCents: Long,

    @field:Schema(
        description = "Código da moeda ISO-4217.",
        example = "BRL",
    )
    val currency: String,

    @field:Schema(
        description = "Saldo atual disponível em estoque.",
        example = "12",
    )
    val stockQuantity: Int,

    @field:Schema(
        description = "Instante UTC de criação do produto.",
        example = "2026-12-13T06:00:00Z",
    )
    val createdAt: Instant,
)
