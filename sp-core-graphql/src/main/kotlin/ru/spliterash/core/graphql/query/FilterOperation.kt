package ru.spliterash.core.graphql.query

import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Predicate
import org.hibernate.query.criteria.HibernateCriteriaBuilder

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

    /**
     * The same condition on a loaded non-null value of a property of [type], for subscriptions; it must agree with [predicate].
     * Null when the operation exists only in SQL: a subscription with such a filter is refused.
     */
    fun matcher(type: Class<*>, value: Any): ((Any) -> Boolean)? = null
}
