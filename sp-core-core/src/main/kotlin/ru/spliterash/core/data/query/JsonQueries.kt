package ru.spliterash.core.data.query

import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Predicate
import org.hibernate.query.criteria.HibernateCriteriaBuilder

/**
 * The scalar at a JSON path of a `jsonb` column, cast to [type]: usable in `where`, `group by`, `order by` and aggregates.
 * A missing key gives `NULL`, not an error. [path] is an SQL/JSON path such as `$.weapon`.
 */
fun <T> CriteriaBuilder.jsonValue(column: Expression<*>, path: String, type: Class<T>): Expression<T> =
    (this as HibernateCriteriaBuilder).jsonValue(column, path, type)

/** Whether the `jsonb` [column] contains [json]: `[{"key":"map"}]` is contained in a list that has an element with this key. */
fun CriteriaBuilder.jsonContains(column: Expression<*>, json: String): Predicate =
    isTrue(function(SpCoreFunctionContributor.JSON_CONTAINS, Boolean::class.javaObjectType, column, literal(json)))
