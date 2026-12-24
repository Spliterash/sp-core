package ru.spliterash.core.test

import graphql.ExecutionResult
import org.reactivestreams.Publisher
import org.springframework.graphql.ExecutionGraphQlResponse
import org.springframework.graphql.ExecutionGraphQlService
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextImpl
import ru.spliterash.core.security.principal.JwtRoles
import ru.spliterash.core.security.principal.PrincipalAuthentication
import ru.spliterash.core.security.principal.PrincipalResolver
import ru.spliterash.core.security.principal.SecurityPrincipal
import ru.spliterash.core.security.principal.TokenPrincipalResolver
import org.springframework.graphql.support.DefaultExecutionGraphQlRequest
import reactor.core.publisher.Flux
import java.util.Locale
import java.util.UUID

/**
 * Executes GraphQL documents against the application without HTTP. The caller is anonymous until [asAccount]: its token is signed
 * by [tokens] and read back through the same [PrincipalResolver] the application uses for real tokens.
 */
class GraphQlHarness(
    private val service: ExecutionGraphQlService,
    private val tokens: TestTokens = TestTokens(),
    private val resolver: PrincipalResolver = TokenPrincipalResolver(),
    private val principal: SecurityPrincipal = SecurityPrincipal.ANONYMOUS,
) {
    fun asAnonymous() = GraphQlHarness(service, tokens, resolver, SecurityPrincipal.ANONYMOUS)

    fun asAccount(id: UUID, roles: Collection<String> = emptyList()): GraphQlHarness {
        val jwt = tokens.decoder.decode(tokens.token(id, roles))
        return GraphQlHarness(service, tokens, resolver, resolver.fromJwt(jwt, JwtRoles.of(jwt)))
    }

    fun execute(document: String, variables: Map<String, Any?> = emptyMap(), context: Map<String, Any> = emptyMap()): GraphQlResult =
        GraphQlResult(respond(document, variables, context).toMap())

    /** The events of a subscription [document]; fails when it is refused, and a refusal itself is read with [execute]. */
    fun subscribe(document: String, variables: Map<String, Any?> = emptyMap()): Flux<GraphQlResult> {
        val response = respond(document, variables, emptyMap())
        check(response.errors.isEmpty()) { response.errors.joinToString { it.message.orEmpty() } }
        return Flux.from(response.getData<Publisher<ExecutionResult>>()!!).map { GraphQlResult(it.toSpecification()) }
    }

    private fun respond(document: String, variables: Map<String, Any?>, context: Map<String, Any>): ExecutionGraphQlResponse {
        val request = DefaultExecutionGraphQlRequest(document, null, variables, null, UUID.randomUUID().toString(), Locale.ROOT)
        if (context.isNotEmpty()) request.configureExecutionInput { _, builder -> builder.graphQLContext(context).build() }
        val previous = SecurityContextHolder.getContext()
        SecurityContextHolder.setContext(SecurityContextImpl(PrincipalAuthentication(principal)))
        try {
            return service.execute(request).block()!!
        } finally {
            SecurityContextHolder.setContext(previous)
        }
    }
}
