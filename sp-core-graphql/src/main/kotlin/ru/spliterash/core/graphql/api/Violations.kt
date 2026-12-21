package ru.spliterash.core.graphql.api

import ru.spliterash.core.annotations.Violation

/** Collects the violations of one operation. */
class Violations {
    private val items = ArrayList<Violation>()

    val size: Int get() = items.size
    val isEmpty: Boolean get() = items.isEmpty()

    fun add(path: List<String>, code: String, message: String) {
        items += Violation(path, code, message)
    }

    fun addAll(violations: Collection<Violation>) {
        items += violations
    }

    fun toList(): List<Violation> = items.toList()
}
