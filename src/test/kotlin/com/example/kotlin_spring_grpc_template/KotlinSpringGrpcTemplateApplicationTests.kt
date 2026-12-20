package com.example.kotlin_spring_grpc_template

import org.junit.jupiter.api.Test
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles

@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureTestGrpcTransport
@ActiveProfiles("test")
class KotlinSpringGrpcTemplateApplicationTests {

    @Test
    fun contextLoads() {
    }

}
