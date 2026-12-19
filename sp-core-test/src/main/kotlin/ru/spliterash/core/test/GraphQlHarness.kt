package ru.spliterash.core.test

import org.springframework.graphql.ExecutionGraphQlService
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

    override fun toString() = spec.toString()
}

/** Executes GraphQL documents against the application without HTTP. */
class GraphQlHarness(private val service: ExecutionGraphQlService) {
    fun execute(document: String, variables: Map<String, Any?> = emptyMap(), context: Map<String, Any> = emptyMap()): GraphQlResult {
        val request = DefaultExecutionGraphQlRequest(document, null, variables, null, UUID.randomUUID().toString(), Locale.ROOT)
        if (context.isNotEmpty()) request.configureExecutionInput { _, builder -> builder.graphQLContext(context).build() }
        return GraphQlResult(service.execute(request).block()!!.toMap())
    }
}
