package ru.spliterash.core.annotations

/** The values of the [Input] properties of an entity before a change; the generated `XSnapshot` implements it. */
public interface Snapshot<E : Any> {
    /** Version the entity had before the change. */
    public val version: Int
}
