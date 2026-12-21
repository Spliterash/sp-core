package ru.spliterash.core.data.query

import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Predicate

/** Rows whose [text] is similar to a part of [query] by trigrams: typos and parts of words match. Uses a `gin_trgm_ops` index when there is one. */
fun CriteriaBuilder.search(text: Expression<String>, query: String): Predicate =
    isTrue(function(SpCoreFunctionContributor.SEARCH, Boolean::class.javaObjectType, text, literal(query)))

/** Relevance of [text] for [query] from 0 to 1, for `order by ... desc`. */
fun CriteriaBuilder.searchRank(text: Expression<String>, query: String): Expression<Double> =
    function(SpCoreFunctionContributor.SEARCH_RANK, Double::class.javaObjectType, text, literal(query))
