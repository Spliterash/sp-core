package ru.spliterash.core.annotations

/**
 * Typed create lifecycle hooks for [E], receiving the generated `Create<E>Input` (both persistent fields and any
 * `@ApiExtra` fields). Implemented as a Spring `@Component`; the generated mutation calls it directly so errors thrown
 * by any hook appear in `Create<E>Result`.
 */
public interface CreateHooks<E : Any, I : Any> {
    /** After decoding and before the input is applied to the new [entity]. */
    public fun beforeApplyCreate(entity: E, input: I) {}

    /** After the input is applied and validated, before the flush. */
    public fun beforeCreate(entity: E, input: I) {}

    /** After the flush, inside the same transaction. */
    public fun afterCreate(entity: E, input: I) {}
}
