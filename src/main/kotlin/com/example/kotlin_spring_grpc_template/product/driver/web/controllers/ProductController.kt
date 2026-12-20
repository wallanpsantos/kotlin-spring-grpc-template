package com.example.kotlin_spring_grpc_template.product.driver.web.controllers

import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.CreateProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.GetProductInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.ListProductsInputPort
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.GetProductQuery
import com.example.kotlin_spring_grpc_template.product.application.ports.`in`.queries.ListProductsQuery
import com.example.kotlin_spring_grpc_template.product.driver.web.dto.request.CreateProductWebRequest
import com.example.kotlin_spring_grpc_template.product.driver.web.dto.response.ProductWebResponse
import com.example.kotlin_spring_grpc_template.product.driver.web.mappers.toCommand
import com.example.kotlin_spring_grpc_template.product.driver.web.mappers.toWebResponse
import com.example.kotlin_spring_grpc_template.product.driver.web.openapi.ProductOpenApi
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageQuery
import com.example.kotlin_spring_grpc_template.shared.application.pagination.PageResult
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Driving Adapter REST do módulo `product`. Criação e consulta por ID compartilham as mesmas `InputPort`s
 * utilizadas pelo servidor gRPC (`ProductGrpcService`); já a listagem paginada REST utiliza
 * `ListProductsInputPort` (com `totalElements`/`totalPages`), enquanto o streaming gRPC utiliza
 * `StreamProductsInputPort` (consulta limitada sem `COUNT(*)`).
 *
 * Rotas, validação e documentação OpenAPI são herdadas de [ProductOpenApi]; não as repita aqui, pois o
 * contrato HTTP deve ter uma única fonte (ADR-005).
 */
@RestController
class ProductController(
    private val createProductInputPort: CreateProductInputPort,
    private val getProductInputPort: GetProductInputPort,
    private val listProductsInputPort: ListProductsInputPort,
) : ProductOpenApi {

    override fun create(request: CreateProductWebRequest): ResponseEntity<ProductWebResponse> {
        val created = createProductInputPort.execute(request.toCommand())
        return ResponseEntity.status(HttpStatus.CREATED).body(created.toWebResponse())
    }

    override fun getById(id: UUID): ResponseEntity<ProductWebResponse> {
        val product = getProductInputPort.execute(GetProductQuery(id))
        return ResponseEntity.ok(product.toWebResponse())
    }

    override fun list(
        category: String?,
        page: Int,
        size: Int,
    ): ResponseEntity<PageResult<ProductWebResponse>> {
        val result = listProductsInputPort.execute(
            ListProductsQuery(
                category = category,
                pageQuery = PageQuery(page = page, size = size),
            ),
        )
        return ResponseEntity.ok(result.map { it.toWebResponse() })
    }
}
