package ru.spliterash.core.graphql

/** A query that is deeper or heavier than the limits allow. */
class QueryTooComplexException(message: String) : RuntimeException(message, null, true, false)
