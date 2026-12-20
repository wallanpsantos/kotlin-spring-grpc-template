package com.example.kotlin_spring_grpc_template.order.driven.postgres.repositories

import com.example.kotlin_spring_grpc_template.order.driven.postgres.entities.OrderEntity
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface OrderJpaRepository : JpaRepository<OrderEntity, UUID>
