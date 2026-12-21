package ru.spliterash.core.graphql.query

import jakarta.persistence.EntityNotFoundException
import ru.spliterash.core.graphql.ApiRegistry
import ru.spliterash.core.graphql.BadRequestException
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.api.ApiField
import ru.spliterash.core.graphql.api.ApiKind
import ru.spliterash.core.graphql.api.ProxyIds
import ru.spliterash.core.security.policy.Tri
import java.util.UUID

/** Compiles a client filter to an [EntityMatcher]; an operation that exists only in SQL is refused, not silently false. */
internal class MatcherCompiler(
    private val registry: ApiRegistry,
    private val operations: Map<String, FilterOperation>,
    private val typeOf: (ApiDescriptor<*>, String) -> Class<*>,
) {
    private val ids = LinkedHashMap<List<String>, Set<UUID>>()

    fun compile(d: ApiDescriptor<*>, filter: Map<String, Any?>): EntityMatcher =
        EntityMatcher(ids, node(d, filter, emptyList(), required = true) ?: { Tri.TRUE })

    /** Null for a filter without conditions, as in the SQL. [required]: every match satisfies this part, so its ids can route. */
    @Suppress("UNCHECKED_CAST")
    private fun node(d: ApiDescriptor<*>, filter: Map<String, Any?>, path: List<String>, required: Boolean): ((Any?) -> Tri)? {
        val parts = filter.filterValues { it != null }.mapNotNull { (key, value) ->
            when (key) {
                "and" -> all((value as List<Map<String, Any?>>).mapNotNull { node(d, it, path, required) })
                "or" -> any((value as List<Map<String, Any?>>).mapNotNull { node(d, it, path, false) })
                "not" -> node(d, value as Map<String, Any?>, path, false)?.let { inner -> { entity -> !inner(entity) } }
                else -> field(d, key, value as? Map<String, Any?> ?: throw unsupported(key), path + key, required)
            }
        }
        return if (parts.isEmpty()) null else all(parts)
    }

    @Suppress("UNCHECKED_CAST")
    private fun field(d: ApiDescriptor<*>, name: String, value: Map<String, Any?>, path: List<String>, required: Boolean): ((Any?) -> Tri)? {
        val field = d.fields.firstOrNull { it.name == name } as ApiField<Any>? ?: throw BadRequestException("Unknown filter field $name")
        if (field.kind == ApiKind.ENTITY) {
            val inner = node(registry.entity(field.typeName), value, path, required) ?: return null
            return { entity -> inner(read(field, entity)) }
        }
        val type = typeOf(d, name)
        val tests = value.filterValues { it != null }.map { (operation, operand) -> operation(type, operation, operand!!, path, required) }
        return all(tests).let { test -> { entity -> test(read(field, entity)) } }
    }

    private fun operation(type: Class<*>, name: String, operand: Any, path: List<String>, required: Boolean): (Any?) -> Tri {
        if (name == "isNull") return { actual -> Tri.of((actual == null) == (operand == true)) }
        val operation = operations[name] ?: throw BadRequestException("Unknown filter operation $name")
        val expected = operation.converted(operand, type)
        if (required && type == UUID::class.java && (name == "eq" || name == "in")) {
            ids.merge(path, (expected as? Collection<*> ?: listOf(expected)).map { it as UUID }.toSet()) { a, b -> a intersect b }
        }
        val test = operation.matcher(type, expected) ?: throw unsupported("${path.joinToString(".")}.$name")
        return { actual -> if (actual == null) Tri.UNKNOWN else Tri.of(test(actual)) }
    }

    /** The value of a field; null when the entity on the way is missing, as after a left join. */
    private fun read(field: ApiField<Any>, entity: Any?): Any? = when {
        entity == null -> null
        field.name == "id" -> ProxyIds.idOf(entity)
        else -> try {
            field.read(entity)
        } catch (_: EntityNotFoundException) {
            null
        }
    }

    private fun all(parts: List<(Any?) -> Tri>): (Any?) -> Tri = { value ->
        val results = parts.map { it(value) }
        if (Tri.FALSE in results) Tri.FALSE else if (Tri.UNKNOWN in results) Tri.UNKNOWN else Tri.TRUE
    }

    private fun any(parts: List<(Any?) -> Tri>): (Any?) -> Tri = { value ->
        val results = parts.map { it(value) }
        if (Tri.TRUE in results) Tri.TRUE else if (Tri.UNKNOWN in results) Tri.UNKNOWN else Tri.FALSE
    }

    private fun unsupported(what: String) = BadRequestException("The filter $what is not supported in a subscription")
}
