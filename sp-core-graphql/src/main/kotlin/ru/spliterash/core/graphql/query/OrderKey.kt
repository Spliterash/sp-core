package ru.spliterash.core.graphql.query

/** One sort key: a property path (through to-one references) and the direction. */
internal class OrderKey(val chain: List<String>, val descending: Boolean) {
    val label get() = chain.joinToString(".") + if (descending) ":D" else ":A"
}
