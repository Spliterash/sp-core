package ru.spliterash.core.gradle.roles

/** A syntax or type error in a condition: [offset] is the position in the expression text. */
internal class ConditionError(val offset: Int, message: String) : RuntimeException(message)

// ---- syntax
