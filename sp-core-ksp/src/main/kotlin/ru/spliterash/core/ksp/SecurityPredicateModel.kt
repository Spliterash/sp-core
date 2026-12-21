package ru.spliterash.core.ksp

/** Custom named security predicate declared with `@ApiSecurityPredicate`. */
data class SecurityPredicateModel(
    val entity: String,
    val name: String,
    val fqn: String,
)
