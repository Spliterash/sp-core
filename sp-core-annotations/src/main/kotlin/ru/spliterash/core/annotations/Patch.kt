package ru.spliterash.core.annotations

/**
 * The value of an input field: [Absent] when the client did not send it, [Set] when it did (possibly `null`).
 */
public sealed interface Patch<out T> {
    /** The field was not in the input. */
    public data object Absent : Patch<Nothing>

    /** The field was in the input. */
    public data class Set<T>(
        /** The value sent, possibly `null`. */
        val value: T,
    ) : Patch<T>
}
