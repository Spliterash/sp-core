package ru.spliterash.core.observability

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.MDC
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID

/** The id of a request in every log record of it: the header `X-Request-Id` of the caller or a new one, also in the response. */
class RequestIdFilter : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val id = request.getHeader(HEADER)?.takeIf { it.isNotBlank() && it.length <= 64 } ?: UUID.randomUUID().toString()
        response.setHeader(HEADER, id)
        MDC.put(KEY, id)
        try {
            chain.doFilter(request, response)
        } finally {
            MDC.remove(KEY)
        }
    }

    companion object {
        const val HEADER = "X-Request-Id"
        const val KEY = "request.id"
    }
}
