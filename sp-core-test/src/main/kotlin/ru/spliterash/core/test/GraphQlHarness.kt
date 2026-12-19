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

/** The result of one query: the data and the errors as the client would see them. */
class GraphQlResult(private val spec: Map<String, Any?>) {
    @Suppress("UNCHECKED_CAST")
    val data: Map<String, Any?>? get() = spec["data"] as Map<String, Any?>?

    @Suppress("UNCHECKED_CAST")
    val errors: List<Map<String, Any?>> get() = (spec["errors"] as List<Map<String, Any?>>?).orEmpty()

    /** The classification of the first error, or null. */
    val classification: String? get() = (errors.firstOrNull()?.get("extensions") as? Map<*, *>)?.get("classification")?.toString()

    /** A key of the extensions of the first error, or null. */
    fun extension(name: String): Any? = (errors.firstOrNull()?.get("extensions") as? Map<*, *>)?.get(name)

    /** A value by dotted path, with list indexes as numbers: `productCategory.products.nodes.0.title`. */
    fun get(path: String): Any? {
        var current: Any? = data
        for (part in path.split('.')) {
            current = when (current) {
                is Map<*, *> -> current[part]
                is List<*> -> current.getOrNull(part.toInt())
                else -> return null
            }
        }
        return current
    }

    /** The member (`__typename`) of the union value at [path]; the document must select `__typename`. */
    fun memberName(path: String): String? = (get(path) as? Map<*, *>)?.get("__typename") as? String

    /**
     * The value at [path] (the only field of the data when null), failing the test unless its `__typename` is [typeName]. The message
     * carries what came instead: the `__typename`, and the `code` and `message` when the document selected them.
     */
    fun expectMember(typeName: String, path: String? = null): Map<String, Any?> {
        val at = path ?: data?.keys?.singleOrNull() ?: throw AssertionError("Expected $typeName but the response has no data: $this")
        val value = get(at) as? Map<*, *> ?: throw AssertionError("Expected $typeName at $at but got ${get(at)}; errors: $errors")
        if (value["__typename"] != typeName) {
            throw AssertionError("Expected $typeName at $at but got ${value["__typename"]} (code=${value["code"]}, message=${value["message"]}): $value")
        }
        @Suppress("UNCHECKED_CAST")
        return value as Map<String, Any?>
    }

    /** [expectMember] by the simple name of [T]. */
    inline fun <reified T : Any> expectMember(path: String? = null): Map<String, Any?> = expectMember(T::class.java.simpleName, path)

    override fun toString() = spec.toString()
}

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
