package ru.spliterash.core.annotations

import java.util.UUID

/**
 * Typed update lifecycle hooks for [E], receiving the generated `Update<E>Input` (both persistent `Patch` fields and
 * any `@ApiExtra` fields) and [S] (`<E>Snapshot`). Implemented as a Spring `@Component`; the generated mutation calls
 * it directly so errors thrown by any hook appear in `Update<E>Result` and `BulkUpdate<E>Result`.
 */
public interface UpdateHooks<E : Any, S : Snapshot<E>, I : Any> {
    /** Before the entity [id] is loaded (for locking a parent row or early rejection). Not called in bulk updates. */
    public fun beforeLoadUpdate(id: UUID, input: I) {}

    /** After loading, version and access checks, before the input is applied to [entity]. */
    public fun beforeApplyUpdate(entity: E, input: I) {}

    /** After the input is applied and validated, before the flush; [entity] has new values, [before] the old ones. */
    public fun beforeUpdate(entity: E, before: S, input: I) {}

    /** After the flush, inside the same transaction. */
    public fun afterUpdate(entity: E, before: S, input: I) {}
}
