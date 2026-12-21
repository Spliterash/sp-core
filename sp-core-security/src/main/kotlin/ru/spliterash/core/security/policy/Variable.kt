package ru.spliterash.core.security.policy

/** The variables a condition may use. */
enum class Variable(val sourceName: String) {
    CURRENT_ACCOUNT_ID("currentAccountId"),
    NOW("now"),
    ;

    companion object {
        fun of(name: String): Variable = entries.firstOrNull { it.sourceName == name } ?: error("unknown variable $name")
    }
}
