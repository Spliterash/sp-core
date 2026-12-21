package ru.spliterash.core.security.policy

/** A literal; [value] is a String, Long, Double, Boolean or null (enum constants and ids stay strings). */
data class LiteralOperand(val type: ValueType, val value: Any?) : Operand
