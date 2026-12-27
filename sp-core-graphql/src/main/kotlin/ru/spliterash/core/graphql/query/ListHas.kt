package ru.spliterash.core.graphql.query

import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Predicate
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import ru.spliterash.core.data.query.jsonContains
import tools.jackson.databind.json.JsonMapper

/** `has` of a `@Filterable` list: an element with all the given values. It exists only in SQL, so a subscription refuses it. */
internal object ListHas : FilterOperation {
    private val mapper = JsonMapper()

    override val name = "has"

    override fun applies(type: Class<*>) = List::class.java.isAssignableFrom(type)

    override fun convert(value: Any, type: Class<*>) = value

    override fun predicate(cb: HibernateCriteriaBuilder, path: Expression<*>, value: Any): Predicate =
        cb.jsonContains(path, mapper.writeValueAsString(listOf((value as Map<*, *>).filterValues { it != null })))
}
