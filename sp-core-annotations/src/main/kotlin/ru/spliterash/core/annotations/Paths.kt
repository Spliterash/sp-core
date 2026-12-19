package ru.spliterash.core.annotations

/**
 * A typed path from an entity [R] to a value of type [T], generated for every property (`Product_.category.key`).
 *
 * Besides the property names ([segments]) it carries a reader, so rules and hooks need no reflection. Passing a path of a
 * wrong type where another is expected does not compile.
 */
public open class ApiPath<R : Any, out T>(
    /** The property names of the path. */
    public val segments: List<String>,
    /** Reads the value of the path from a root. */
    public val read: (R) -> T,
) {
    /** The dotted path, e.g. `category.key`. */
    public val name: String get() = segments.joinToString(".")

    /** The dotted path. */
    override fun toString(): String = name
}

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
