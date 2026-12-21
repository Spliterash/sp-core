package ru.spliterash.core.annotations

/**
 * Hooks of an entity, called by the generated mutations inside their transaction. Implement it as a Spring component; the
 * generated mutation calls the implementing class directly, so the errors a hook throws belong to this entity only.
 */
public interface CrudHooks<E : Any, S : Snapshot<E>> {
    /** After the input is applied and validated, before the flush. */
    public fun beforeCreate(entity: E) {}

    /** After the flush. */
    public fun afterCreate(entity: E) {}

    /** [entity] has the new values, [before] the old ones. */
    public fun beforeUpdate(entity: E, before: S) {}

    /** After the flush. */
    public fun afterUpdate(entity: E, before: S) {}

    /** Before the entity is deleted. */
    public fun beforeDelete(entity: E) {}

    /** After the flush. */
    public fun afterDelete(entity: E) {}
}
