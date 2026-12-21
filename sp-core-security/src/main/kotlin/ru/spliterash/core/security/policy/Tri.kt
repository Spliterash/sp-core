package ru.spliterash.core.security.policy

/** Three-valued logic of SQL: a condition that is not TRUE denies. */
enum class Tri {
    TRUE, FALSE, UNKNOWN;

    operator fun not(): Tri = when (this) { TRUE -> FALSE; FALSE -> TRUE; UNKNOWN -> UNKNOWN }

    companion object {
        fun of(b: Boolean) = if (b) TRUE else FALSE
    }
}
