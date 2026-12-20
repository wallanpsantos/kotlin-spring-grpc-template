package com.example.kotlin_spring_grpc_template

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class KotlinSpringGrpcTemplateApplication

fun main(args: Array<String>) {
    runApplication<KotlinSpringGrpcTemplateApplication>(*args)
}
