package ru.spliterash.core.annotations

/**
 * One violated rule.
 *
 * @property path the input field, one element per level (list indexes included)
 * @property code stable machine-readable rule code, e.g. `notNull` or `unique`
 * @property message what is wrong with it
 */
public data class Violation(val path: List<String>, val code: String, val message: String) {
    /** A violation of a top-level field with the code `invalid`. */
    public constructor(path: String, message: String) : this(listOf(path), "invalid", message)

    /** The path as one dotted string, for messages. */
    public val dotted: String get() = path.joinToString(".")
}
