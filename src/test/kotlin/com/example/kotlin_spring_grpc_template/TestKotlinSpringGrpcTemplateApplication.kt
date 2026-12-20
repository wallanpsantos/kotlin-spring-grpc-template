package com.example.kotlin_spring_grpc_template

import org.springframework.boot.fromApplication
import org.springframework.boot.with


fun main(args: Array<String>) {
    fromApplication<KotlinSpringGrpcTemplateApplication>().with(TestcontainersConfiguration::class).run(*args)
}
