package ru.spliterash.core.security.policy

/** What a role gives for one permission: everything, or the rows (or states) where one of the conditions holds. */
sealed interface Grant {
    data object Unconditional : Grant

    data class AnyOf(val conditions: List<Node>) : Grant
}
