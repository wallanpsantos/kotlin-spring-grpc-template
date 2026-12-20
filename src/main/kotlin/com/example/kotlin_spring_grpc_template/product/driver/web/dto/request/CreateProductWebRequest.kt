package com.example.kotlin_spring_grpc_template.product.driver.web.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

/**
 * Payload de `POST /api/v1/products`.
 *
 * Em Kotlin, `@Schema` e as anotações de Bean Validation precisam do alvo `@field:`; sem ele a anotação vai para o
 * parâmetro do construtor e é ignorada pelo Springdoc e pelo Hibernate Validator.
 *
 * `category` é `String` (e não enum) para que um valor inválido chegue ao domínio e resulte em
 * `INVALID_PRODUCT_CATEGORY`, no mesmo formato de erro usado pelo gRPC.
 */
@Schema(description = "Dados para cadastro de um novo produto no catálogo.")
data class CreateProductWebRequest(
    @field:Schema(
        description = "Código SKU único do produto (3 a 64 caracteres alfanuméricos maiúsculos ou hífen).",
        example = "WEB-GRPC-01",
        minLength = 3,
        maxLength = 64,
    )
    @field:NotBlank(message = "O SKU é obrigatório.")
    @field:Size(min = 3, max = 64, message = "O SKU deve ter entre 3 e 64 caracteres.")
    @field:Pattern(
        regexp = "^\\s*[A-Za-z0-9-]+\\s*$",
        message = "O SKU deve conter apenas letras, números e hífen.",
    )
    val sku: String,

    @field:Schema(
        description = "Nome comercial do produto.",
        example = "Livro Spring gRPC",
        maxLength = 160,
    )
    @field:NotBlank(message = "O nome do produto é obrigatório.")
    @field:Size(max = 160, message = "O nome do produto deve ter no máximo 160 caracteres.")
    @field:Pattern(
        regexp = "^[^\\p{Cntrl}]+$",
        message = "O nome do produto não pode conter caracteres de controle.",
    )
    val name: String,

    @field:Schema(
        description = "Categoria do produto no catálogo.",
        example = "BOOKS",
        allowableValues = ["ELECTRONICS", "BOOKS", "HOME", "OTHER"],
        maxLength = 32,
    )
    @field:NotBlank(message = "A categoria é obrigatória (ELECTRONICS, BOOKS, HOME ou OTHER).")
    @field:Size(max = 32, message = "A categoria deve ter no máximo 32 caracteres.")
    val category: String,

    @field:Schema(
        description = "Preço unitário em centavos (inteiro não negativo para evitar imprecisão decimal).",
        example = "11900",
        minimum = "0",
        maximum = "9999999999999",
    )
    @field:Min(value = 0, message = "O preço em centavos não pode ser negativo.")
    @field:Max(value = 9_999_999_999_999L, message = "O preço em centavos excede o limite permitido.")
    val priceInCents: Long,

    @field:Schema(
        description = "Código de moeda ISO-4217 com 3 letras (padrão BRL).",
        example = "BRL",
        defaultValue = "BRL",
        minLength = 3,
        maxLength = 3,
    )
    @field:Size(min = 3, max = 3, message = "A moeda deve conter exatamente 3 letras (ex.: BRL).")
    @field:Pattern(
        regexp = "^[A-Za-z]{3}$",
        message = "A moeda deve conter exatamente 3 letras (ex.: BRL).",
    )
    val currency: String = "BRL",

    @field:Schema(
        description = "Quantidade inicial disponível em estoque.",
        example = "12",
        minimum = "0",
        maximum = "1000000",
    )
    @field:Min(value = 0, message = "O estoque inicial não pode ser negativo.")
    @field:Max(value = 1_000_000, message = "O estoque inicial excede o limite permitido.")
    val initialStock: Int,
)
