package ru.spliterash.core.example.api

import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Predicate
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.ApiFilterOperation
import ru.spliterash.core.annotations.FilterKind
import ru.spliterash.core.graphql.query.FilterOperation

/** A custom filter operation: `price: { divisibleBy: 50 }`. The build adds it to `IntFilter`. */
@Component
@ApiFilterOperation(name = "divisibleBy", filters = [FilterKind.INT], valueType = "Int")
class DivisibleBy : FilterOperation {
    override val name = "divisibleBy"

    override fun applies(type: Class<*>) = type == Int::class.javaObjectType || type == Int::class.javaPrimitiveType

    @Suppress("UNCHECKED_CAST")
    override fun predicate(cb: HibernateCriteriaBuilder, path: Expression<*>, value: Any): Predicate =
        cb.equal(cb.mod(path as Expression<Int>, value as Int), 0)
}
