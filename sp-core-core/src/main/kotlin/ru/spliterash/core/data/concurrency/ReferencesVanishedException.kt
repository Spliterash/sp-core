package ru.spliterash.core.data.concurrency

/** Raised by [ForeignKeyViolationResolver] when the blocking references have disappeared before they could be read: the operation is worth repeating. */
class ReferencesVanishedException(cause: Throwable) : RuntimeException("The blocking references are gone", cause)
