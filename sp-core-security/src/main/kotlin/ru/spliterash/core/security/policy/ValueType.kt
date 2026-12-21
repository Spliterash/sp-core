package ru.spliterash.core.security.policy

/** The type a condition operand has; it decides how a literal is read and which operators apply. */
enum class ValueType { STRING, INT, LONG, DOUBLE, BOOLEAN, ID, INSTANT, DURATION, ENUM, NULL }
