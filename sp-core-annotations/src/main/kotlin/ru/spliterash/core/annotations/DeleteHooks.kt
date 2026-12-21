package ru.spliterash.core.annotations

import java.util.UUID

/**
 * Typed delete lifecycle hooks for [E], receiving the generated `Delete<E>Input` (`id`, `expectedVersion`, and any
 * `@ApiExtra` fields). Implemented as a Spring `@Component`; the generated mutation calls it directly so errors thrown
 * by any hook appear in `Delete<E>Result`.
 */
public interface DeleteHooks<E : Any, I : Any> {
    /** Before the entity [id] is loaded. */
    public fun beforeLoadDelete(id: UUID, input: I) {}

    /** After loading, version and access checks, before the entity is removed. */
    public fun beforeDelete(entity: E, input: I) {}

    /** After the entity is removed and flushed, inside the same transaction. */
    public fun afterDelete(entity: E, input: I) {}
}
