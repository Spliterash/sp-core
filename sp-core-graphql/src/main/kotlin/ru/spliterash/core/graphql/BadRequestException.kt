package ru.spliterash.core.graphql

/** A request the client can fix: malformed arguments. Shown as `BAD_REQUEST`. */
class BadRequestException(message: String) : RuntimeException(message, null, true, false)
