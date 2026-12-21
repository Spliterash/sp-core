package ru.spliterash.core.data.read

/**
 * Read-your-own-writes with a replica: after a user has written, their reads go to the primary for a while.
 * Replace the bean to keep the state elsewhere (for example in Redis when the backend runs in several instances).
 */
interface StickyPrimaryPolicy {
    /** Called after a transaction that is not read-only has committed, in the thread that committed it. */
    fun onCommittedWrite()

    /** Called when a connection is taken for a read-only transaction: `true` means "use the primary". */
    fun mustUsePrimary(): Boolean
}
