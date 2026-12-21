package ru.spliterash.core.graphql

/** A cursor that is damaged or was made for another sorting. */
class InvalidCursorException(message: String) : RuntimeException(message, null, true, false)
