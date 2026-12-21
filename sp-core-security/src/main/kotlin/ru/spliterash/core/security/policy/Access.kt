package ru.spliterash.core.security.policy

/** The decision for the current caller on one permission. */
sealed interface Access {
    /** Nothing is granted. */
    data object None : Access

    /** Every row (or state) is allowed. */
    data object Unconditional : Access

    /** The caller is allowed where at least one of [conditions] holds. */
    class Conditional(val conditions: List<Node>) : Access
}
