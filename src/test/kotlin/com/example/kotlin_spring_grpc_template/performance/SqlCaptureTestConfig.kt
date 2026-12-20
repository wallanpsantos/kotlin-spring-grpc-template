package com.example.kotlin_spring_grpc_template.performance

import org.hibernate.resource.jdbc.spi.StatementInspector
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Infraestrutura de captura de SQLs via `StatementInspector` compartilhada entre guardrails e benchmarks.
 */
class SqlRecorder : StatementInspector {
    private val recording = AtomicBoolean(false)
    private val statements = CopyOnWriteArrayList<String>()

    override fun inspect(sql: String): String {
        if (recording.get()) {
            statements.add(sql)
        }
        return sql
    }

    fun isRecording(): Boolean = recording.get()

    fun <T> capture(block: () -> T): Pair<T, List<String>> {
        statements.clear()
        recording.set(true)
        return try {
            block() to statements.toList()
        } finally {
            recording.set(false)
        }
    }
}

@TestConfiguration(proxyBeanMethods = false)
class SqlCaptureTestConfig {
    @Bean
    fun sqlRecorder(): SqlRecorder = SqlRecorder()

    @Bean
    fun statementInspectorHibernateCustomizer(sqlRecorder: SqlRecorder): HibernatePropertiesCustomizer =
        HibernatePropertiesCustomizer { properties ->
            properties["hibernate.session_factory.statement_inspector"] = sqlRecorder
        }
}
