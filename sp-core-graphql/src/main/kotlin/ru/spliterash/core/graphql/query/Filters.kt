package ru.spliterash.core.graphql.query

import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Predicate
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import ru.spliterash.core.data.query.search
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * One operation of a filter field (`eq`, `like` …). A Spring bean of this type adds an operation to the engine; the type it
 * applies to decides which fields it is offered for.
 */
interface FilterOperation {
    /** Name of the key in the filter input. */
    val name: String

    /** Whether the operation can be applied to a property of [type]. */
    fun applies(type: Class<*>): Boolean

    /**
     * Converts what the client sent to what [predicate] gets. By default every value (or element of a list, or end of a range) is
     * converted to [type], the Java type of the property; an operation whose value has another type overrides it.
     */
    fun convert(value: Any, type: Class<*>): Any = when (value) {
        is List<*> -> value.map { Values.convert(it, type) }
        is Map<*, *> -> Values.convert(value["from"], type) to Values.convert(value["to"], type)
        else -> Values.convert(value, type)
    }!!

    /** The condition for [path] and the client's [value] (already converted by [convert]). */
    fun predicate(cb: HibernateCriteriaBuilder, path: Expression<*>, value: Any): Predicate
}

/** Converts a value from the GraphQL layer or a cursor to the Java type of an entity property. */
internal object Values {
    @Suppress("UNCHECKED_CAST")
    fun convert(value: Any?, type: Class<*>): Any? = when {
        value == null -> null
        type.isEnum -> if (type.isInstance(value)) value else java.lang.Enum.valueOf(type as Class<out Enum<*>>, value.toString())
        type == UUID::class.java -> if (value is UUID) value else UUID.fromString(value.toString())
        type == Instant::class.java -> if (value is Instant) value else Instant.parse(value.toString())
        type == Duration::class.java -> if (value is Duration) value else Duration.parse(value.toString())
        type == Int::class.javaObjectType || type == Int::class.javaPrimitiveType -> (value as? Number)?.toInt() ?: value.toString().toInt()
        type == Long::class.javaObjectType || type == Long::class.javaPrimitiveType -> (value as? Number)?.toLong() ?: value.toString().toLong()
        type == Double::class.javaObjectType || type == Double::class.javaPrimitiveType -> (value as? Number)?.toDouble() ?: value.toString().toDouble()
        type == Boolean::class.javaObjectType || type == Boolean::class.javaPrimitiveType -> value as? Boolean ?: value.toString().toBoolean()
        else -> value
    }
}

@Suppress("UNCHECKED_CAST")
private fun Expression<*>.cmp() = this as Expression<Comparable<Any>>

internal object BuiltinFilters {
    private fun escape(text: String) = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private fun op(name: String, applies: (Class<*>) -> Boolean = { true }, block: (HibernateCriteriaBuilder, Expression<*>, Any) -> Predicate) = object : FilterOperation {
        override val name = name
        override fun applies(type: Class<*>) = applies(type)
        override fun predicate(cb: HibernateCriteriaBuilder, path: Expression<*>, value: Any) = block(cb, path, value)
    }

    private val ordered = { t: Class<*> -> t != Boolean::class.javaObjectType && t != Boolean::class.javaPrimitiveType && t != UUID::class.java && !t.isEnum }
    private val text = { t: Class<*> -> t == String::class.java }

    val all: List<FilterOperation> = listOf(
        op("eq") { cb, p, v -> cb.equal(p, v) },
        op("in") { cb, p, v -> p.`in`(v as Collection<*>) },
        op("lt", ordered) { cb, p, v -> cb.lessThan(p.cmp(), v as Comparable<Any>) },
        op("le", ordered) { cb, p, v -> cb.lessThanOrEqualTo(p.cmp(), v as Comparable<Any>) },
        op("gt", ordered) { cb, p, v -> cb.greaterThan(p.cmp(), v as Comparable<Any>) },
        op("ge", ordered) { cb, p, v -> cb.greaterThanOrEqualTo(p.cmp(), v as Comparable<Any>) },
        op("between", ordered) { cb, p, v -> (v as Pair<*, *>).let { cb.between(p.cmp(), it.first as Comparable<Any>, it.second as Comparable<Any>) } },
        op("like", text) { cb, p, v -> cb.like(cb.lower(p as Expression<String>), "%" + escape(v.toString()).lowercase() + "%", '\\') },
        op("startsWith", text) { cb, p, v -> cb.like(cb.lower(p as Expression<String>), escape(v.toString()).lowercase() + "%", '\\') },
        op("search", text) { cb, p, v -> cb.search(p as Expression<String>, v.toString()) },
    )
}
