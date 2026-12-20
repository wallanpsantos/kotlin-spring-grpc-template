package com.example.kotlin_spring_grpc_template.order.config.properties

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated

/**
 * Propriedades do cliente gRPC de `order`, isoladas em `config/properties`
 * e repassadas apenas via `OrderBeanConfig` (nunca importadas diretamente pelo adapter).
 */
@Validated
@ConfigurationProperties(prefix = "app.order.catalog-grpc")
data class OrderGrpcClientProperties(
    @field:NotBlank(message = "O nome do canal gRPC é obrigatório.")
    val channelName: String = "product-catalog",

    @field:Min(value = 1, message = "O deadline do cliente gRPC deve ser de pelo menos 1ms.")
    @field:Max(value = 30_000, message = "O deadline do cliente gRPC deve ser no máximo 30000ms.")
    val deadlineMs: Long = 2000L,
)
