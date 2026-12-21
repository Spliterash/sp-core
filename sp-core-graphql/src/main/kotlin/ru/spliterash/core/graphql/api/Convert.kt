package ru.spliterash.core.graphql.api

/** Conversion of a GraphQL argument value to a Kotlin value; reports what is wrong with it into [Violations] and returns null then. */
typealias Convert<T> = (raw: Any, path: List<String>, v: Violations) -> T?
