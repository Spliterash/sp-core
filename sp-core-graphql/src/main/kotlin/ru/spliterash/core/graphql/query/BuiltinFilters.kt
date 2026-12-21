package ru.spliterash.core.graphql.query

import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Predicate
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import ru.spliterash.core.data.query.search
import java.util.UUID

internal object BuiltinFilters {
    private fun escape(text: String) = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private fun op(
        name: String,
        applies: (Class<*>) -> Boolean = { true },
        matches: ((Any, Any) -> Boolean)? = null,
        inMemory: (Class<*>) -> Boolean = { true },
        block: (HibernateCriteriaBuilder, Expression<*>, Any) -> Predicate,
    ) = object : FilterOperation {
        override val name = name
        override fun applies(type: Class<*>) = applies(type)
        override fun predicate(cb: HibernateCriteriaBuilder, path: Expression<*>, value: Any) = block(cb, path, value)
        override fun matcher(type: Class<*>, value: Any): ((Any) -> Boolean)? = matches?.takeIf { inMemory(type) }?.let { m -> { actual -> m(actual, value) } }
    }

    private val ordered = { t: Class<*> -> t != Boolean::class.javaObjectType && t != Boolean::class.javaPrimitiveType && t != UUID::class.java && !t.isEnum }
    private val text = { t: Class<*> -> t == String::class.java }

    // The order of texts is that of the database collation, which memory cannot reproduce.
    private val comparable = { t: Class<*> -> t != String::class.java }

    @Suppress("UNCHECKED_CAST")
    private fun compare(a: Any, b: Any?) = (a as Comparable<Any>).compareTo(b!!)

    private fun comparison(name: String, holds: (Int) -> Boolean, block: (HibernateCriteriaBuilder, Expression<*>, Any) -> Predicate) =
        op(name, ordered, { actual, value -> holds(compare(actual, value)) }, comparable, block)

    val all: List<FilterOperation> = listOf(
        op("eq", matches = { actual, value -> actual == value }) { cb, p, v -> cb.equal(p, v) },
        op("in", matches = { actual, value -> actual in value as Collection<*> }) { cb, p, v -> p.`in`(v as Collection<*>) },
        comparison("lt", { it < 0 }) { cb, p, v -> cb.lessThan(p.cmp(), v as Comparable<Any>) },
        comparison("le", { it <= 0 }) { cb, p, v -> cb.lessThanOrEqualTo(p.cmp(), v as Comparable<Any>) },
        comparison("gt", { it > 0 }) { cb, p, v -> cb.greaterThan(p.cmp(), v as Comparable<Any>) },
        comparison("ge", { it >= 0 }) { cb, p, v -> cb.greaterThanOrEqualTo(p.cmp(), v as Comparable<Any>) },
        op("between", ordered, { actual, value -> (value as Pair<*, *>).let { compare(actual, it.first) >= 0 && compare(actual, it.second) <= 0 } }, comparable) { cb, p, v ->
            (v as Pair<*, *>).let { cb.between(p.cmp(), it.first as Comparable<Any>, it.second as Comparable<Any>) }
        },
        op("like", text, { actual, value -> value.toString().lowercase() in actual.toString().lowercase() }) { cb, p, v ->
            cb.like(cb.lower(p as Expression<String>), "%" + escape(v.toString()).lowercase() + "%", '\\')
        },
        op("startsWith", text, { actual, value -> actual.toString().lowercase().startsWith(value.toString().lowercase()) }) { cb, p, v ->
            cb.like(cb.lower(p as Expression<String>), escape(v.toString()).lowercase() + "%", '\\')
        },
        op("search", text) { cb, p, v -> cb.search(p as Expression<String>, v.toString()) },
    )
}
