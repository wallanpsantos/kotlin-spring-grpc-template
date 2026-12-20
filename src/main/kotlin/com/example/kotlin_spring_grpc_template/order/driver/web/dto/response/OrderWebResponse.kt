package com.example.kotlin_spring_grpc_template.order.driver.web.dto.response

import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant
import java.util.UUID

/**
 * Representação HTTP de um pedido. `productSku`, `productName` e `unitPriceInCents` são capturados do catálogo no
 * momento da reserva e não acompanham alterações posteriores do produto.
 */
@Schema(description = "Representação de um pedido confirmado após reserva de estoque no catálogo.")
data class OrderWebResponse(
    @field:Schema(
        description = "Identificador único (UUID) do pedido.",
        example = "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
    )
    val id: UUID,

    @field:Schema(
        description = "Identificador UUID do produto comprado.",
        example = "550e8400-e29b-41d4-a716-446655440000",
    )
    val productId: UUID,

    @field:Schema(
        description = "Código SKU do produto capturado no momento da reserva.",
        example = "WEB-GRPC-01",
    )
    val productSku: String,

    @field:Schema(
        description = "Nome do produto capturado no momento da reserva.",
        example = "Livro Spring gRPC",
    )
    val productName: String,

    @field:Schema(
        description = "Quantidade reservada para o pedido.",
        example = "3",
    )
    val quantity: Int,

    @field:Schema(
        description = "Preço unitário em centavos retornado pelo catálogo.",
        example = "11900",
    )
    val unitPriceInCents: Long,

    @field:Schema(
        description = "Valor total do pedido em centavos (unitPriceInCents * quantity).",
        example = "35700",
    )
    val totalPriceInCents: Long,

    @field:Schema(
        description = "Código da moeda ISO-4217.",
        example = "BRL",
    )
    val currency: String,

    @field:Schema(
        description = "Status atual do pedido.",
        example = "CONFIRMED",
        allowableValues = ["CONFIRMED"],
    )
    val status: String,

    @field:Schema(
        description = "Instante UTC de criação do pedido.",
        example = "2026-12-13T06:30:00Z",
    )
    val createdAt: Instant,
)
