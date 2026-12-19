package ru.spliterash.core.annotations

/** The values of the [Input] properties of an entity before a change; the generated `XSnapshot` implements it. */
public interface Snapshot<E : Any> {
    /** Version the entity had before the change. */
    public val version: Int
}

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

/** Custom operations on one entity: every `@Action` function becomes a mutation that loads the entity and checks permission and version. */
public interface EntityActions<E : Any>

/** Custom operations without an entity: every `@Action` function becomes a mutation. */
public interface GlobalActions

/** Custom connections of parent entities: every `@Connection` function loads the children of a batch of parents. */
public interface Connections<P : Any>
