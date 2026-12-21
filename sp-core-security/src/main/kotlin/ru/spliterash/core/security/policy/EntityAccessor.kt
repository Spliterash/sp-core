package ru.spliterash.core.security.policy

import java.util.UUID

/**
 * Reads values of entities for the in-memory evaluator. The implementation comes from the generated model (no reflection);
 * [idOf] must not initialise a Hibernate proxy.
 */
interface EntityAccessor {
    /** The value of [field] of [entity], which has the GraphQL type [type]; a reference is returned as it is (a proxy stays one). */
    fun read(type: String, entity: Any, field: String): Any?

    /** The id of an entity or of an uninitialised proxy. */
    fun idOf(entity: Any): UUID?
}
