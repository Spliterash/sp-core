package ru.spliterash.core.test

import org.springframework.graphql.ExecutionGraphQlService
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextImpl
import ru.spliterash.core.security.principal.JwtRoles
import ru.spliterash.core.security.principal.PrincipalAuthentication
import ru.spliterash.core.security.principal.PrincipalResolver
import ru.spliterash.core.security.principal.SecurityPrincipal
import ru.spliterash.core.security.principal.TokenPrincipalResolver
import org.springframework.graphql.support.DefaultExecutionGraphQlRequest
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

    fun execute(document: String, variables: Map<String, Any?> = emptyMap(), context: Map<String, Any> = emptyMap()): GraphQlResult {
        val request = DefaultExecutionGraphQlRequest(document, null, variables, null, UUID.randomUUID().toString(), Locale.ROOT)
        if (context.isNotEmpty()) request.configureExecutionInput { _, builder -> builder.graphQLContext(context).build() }
        val previous = SecurityContextHolder.getContext()
        SecurityContextHolder.setContext(SecurityContextImpl(PrincipalAuthentication(principal)))
        try {
            return GraphQlResult(service.execute(request).block()!!.toMap())
        } finally {
            SecurityContextHolder.setContext(previous)
        }
    }
}
