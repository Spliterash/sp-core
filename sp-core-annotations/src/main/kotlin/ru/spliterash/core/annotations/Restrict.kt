package ru.spliterash.core.annotations

/**
 * Which operations a `@Restricted` property protects.
 */
public enum class Restrict {
    /** Requires `fields.<name>.read` to read and (when `@Input`) `fields.<name>.write` to write. */
    READ_WRITE,

    /** Requires `fields.<name>.read` to read; writing (when `@Input`) needs no extra field grant. */
    READ,

    /** Requires `fields.<name>.write` to write (requires `@Input`); reading needs no extra field grant. */
    WRITE,
}
