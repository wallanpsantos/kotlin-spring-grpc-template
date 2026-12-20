package com.example.kotlin_spring_grpc_template.config.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Filtro HTTP global responsável por aplicar cabeçalhos defensivos de segurança nas respostas.
 *
 * Mantém Swagger UI e OpenAPI (`/v3/api-docs`) funcionais em desenvolvimento e aplica `Cache-Control: no-store`
 * e `Content-Security-Policy` restritiva para endpoints sob `/api/`.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class HttpSecurityHeadersFilter : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        response.setHeader("X-Content-Type-Options", "nosniff")
        response.setHeader("X-Frame-Options", "DENY")
        response.setHeader("Referrer-Policy", "no-referrer")

        if (request.requestURI.startsWith("/api/")) {
            response.setHeader("Cache-Control", "no-store")
            response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'")
        }

        filterChain.doFilter(request, response)
    }
}
