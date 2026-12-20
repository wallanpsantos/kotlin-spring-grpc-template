package com.example.kotlin_spring_grpc_template.product.driver.grpc.mappers

import com.example.contracts.product.v1.CreateProductGrpcRequest
import com.example.contracts.product.v1.GetProductGrpcRequest
import com.example.contracts.product.v1.ProductCategoryProto
import com.example.contracts.product.v1.ProductGrpcResponse
import com.example.contracts.product.v1.ReserveStockGrpcRequest
import com.example.contracts.product.v1.StreamProductsGrpcRequest
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.CreateProductCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.commands.ReserveStockCommand
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.GetProductQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.StreamProductsQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.results.ProductResult
import java.util.UUID

fun CreateProductGrpcRequest.toCommand(): CreateProductCommand {
    require(sku.length <= 128) { "O SKU informado excede o tamanho máximo permitido." }
    require(name.length <= 256) { "O nome do produto excede o tamanho máximo permitido." }
    require(currency.length <= 16) { "O código de moeda informado excede o tamanho máximo permitido." }
    val categoryName = category.toCategoryName()
        ?: throw IllegalArgumentException("A categoria do produto deve ser informada com um valor válido.")

    return CreateProductCommand(
        sku = sku,
        name = name,
        category = categoryName,
        priceInCents = priceInCents,
        currency = currency.ifBlank { "BRL" },
        initialStock = initialStock,
    )
}

fun GetProductGrpcRequest.toQuery(): GetProductQuery =
    GetProductQuery(productId = parseUuid(productId))

fun ReserveStockGrpcRequest.toCommand(): ReserveStockCommand =
    ReserveStockCommand(
        productId = parseUuid(productId),
        quantity = quantity,
    )

fun StreamProductsGrpcRequest.toQuery(): StreamProductsQuery {
    val limit = if (maxResults <= 0) 20 else maxResults.coerceAtMost(100)
    return StreamProductsQuery(
        category = categoryFilter.toCategoryName(),
        maxResults = limit,
    )
}

fun ProductResult.toGrpcResponse(): ProductGrpcResponse =
    ProductGrpcResponse.newBuilder()
        .setId(id.toString())
        .setSku(sku)
        .setName(name)
        .setCategory(category.toCategoryProto())
        .setPriceInCents(priceInCents)
        .setCurrency(currency)
        .setStockQuantity(stockQuantity)
        .setCreatedAt(createdAt.toString())
        .build()

private fun ProductCategoryProto.toCategoryName(): String? =
    when (this) {
        ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS -> "ELECTRONICS"
        ProductCategoryProto.PRODUCT_CATEGORY_PROTO_BOOKS -> "BOOKS"
        ProductCategoryProto.PRODUCT_CATEGORY_PROTO_HOME -> "HOME"
        ProductCategoryProto.PRODUCT_CATEGORY_PROTO_OTHER -> "OTHER"
        ProductCategoryProto.PRODUCT_CATEGORY_PROTO_UNSPECIFIED -> null
        ProductCategoryProto.UNRECOGNIZED ->
            throw IllegalArgumentException("Categoria Protobuf não reconhecida pelo servidor.")
    }

private fun String.toCategoryProto(): ProductCategoryProto =
    when (uppercase()) {
        "ELECTRONICS" -> ProductCategoryProto.PRODUCT_CATEGORY_PROTO_ELECTRONICS
        "BOOKS" -> ProductCategoryProto.PRODUCT_CATEGORY_PROTO_BOOKS
        "HOME" -> ProductCategoryProto.PRODUCT_CATEGORY_PROTO_HOME
        "OTHER" -> ProductCategoryProto.PRODUCT_CATEGORY_PROTO_OTHER
        else -> throw IllegalStateException("Categoria de produto não mapeada para o contrato Protobuf: '$this'.")
    }

private fun parseUuid(raw: String): UUID {
    require(raw.isNotBlank()) { "O identificador do produto (product_id) é obrigatório." }
    require(raw.length <= 64) { "O identificador do produto (product_id) excede o tamanho máximo permitido." }
    return try {
        UUID.fromString(raw.trim())
    } catch (exception: IllegalArgumentException) {
        throw IllegalArgumentException("O identificador do produto (product_id) não é um UUID válido.", exception)
    }
}
