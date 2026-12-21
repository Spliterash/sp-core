package ru.spliterash.core.ksp

/**
 * Where a directive is applied: [target] is `Type`, `Type.field` or `Type.field(argument)` of the assembled schema,
 * [directive] the application with its arguments, e.g. `@templated(name: "welcome")`.
 */
data class DirectiveApplication(val target: String, val directive: String)
