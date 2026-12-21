package ru.spliterash.core.annotations

/** How the transitions of one entity are serialized. */
public enum class StateLock {
    /** The `@Version` of the entity: a parallel transition fails with a version conflict and is repeated by its caller. */
    VERSION,

    /** The row is locked `FOR UPDATE` before the guards are checked: the second event waits and sees the new state. */
    PESSIMISTIC_WRITE,
}
