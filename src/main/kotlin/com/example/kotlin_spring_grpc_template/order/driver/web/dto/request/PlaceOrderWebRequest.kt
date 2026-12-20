package com.example.kotlin_spring_grpc_template.order.driver.web.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import java.util.UUID

/**
 * Payload de `POST /api/v1/orders`.
 *
 * `productId` é nulável de propósito: um `productId` ausente deve produzir `400` com `fields.productId`
 * (via `@field:NotNull`) em vez de uma falha de desserialização sem o mapa de campos. O mapper converte para
 * não nulo com `requireNotNull`.
 */
@Schema(description = "Dados para criação de um pedido com reserva de estoque via gRPC.")
data class PlaceOrderWebRequest(
    @field:Schema(
        description = "Identificador UUID do produto a ser comprado no catálogo.",
        example = "550e8400-e29b-41d4-a716-446655440000",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    @field:NotNull(message = "O identificador do produto (productId) é obrigatório.")
    val productId: UUID?,

    @field:Schema(
        description = "Quantidade de unidades solicitadas no pedido.",
        example = "3",
        minimum = "1",
        maximum = "100000",
    )
    @field:Min(value = 1, message = "A quantidade deve ser no mínimo 1.")
    @field:Max(value = 100_000, message = "A quantidade máxima permitida por pedido é 100000.")
    val quantity: Int,
)
