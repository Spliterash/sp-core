package ru.spliterash.core.ksp

/** A root query or subscription declared with `@ApiQuery` / `@ApiSubscription`. */
data class NamedRootModel(val entity: String, val name: String)
