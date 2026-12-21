package ru.spliterash.core.data.concurrency

/**
 * Turns a failure of the finished transaction into the error the client should see (for example a foreign key
 * violation into `HasReferences`). Called after the rollback; it may read the database in a new transaction.
 */
fun interface ConstraintViolationResolver {
    /** The error to throw instead of [error], or null when this resolver does not know it. */
    fun resolve(error: Throwable): Throwable?
}
