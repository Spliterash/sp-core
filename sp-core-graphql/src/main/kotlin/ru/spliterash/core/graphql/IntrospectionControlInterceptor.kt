package ru.spliterash.core.graphql

import org.springframework.graphql.server.WebGraphQlInterceptor
import org.springframework.graphql.server.WebGraphQlRequest
import org.springframework.graphql.server.WebGraphQlResponse
import reactor.core.publisher.Mono

/** The header \`x-disable-introspection\` turns introspection off for the request. */
class IntrospectionControlInterceptor : WebGraphQlInterceptor {
    override fun intercept(request: WebGraphQlRequest, chain: WebGraphQlInterceptor.Chain): Mono<WebGraphQlResponse> {
        if (request.headers.getFirst(HEADER)?.equals("false", ignoreCase = true) == false) {
            request.configureExecutionInput { _, builder -> builder.graphQLContext(mapOf(ApiLimitsInstrumentation.NO_INTROSPECTION to true)).build() }
        }
        return chain.next(request)
    }

    companion object {
        const val HEADER = "x-disable-introspection"
    }
}
