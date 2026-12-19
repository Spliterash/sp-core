package ru.spliterash.core.graphql

import graphql.schema.DataFetchingEnvironment

/**
 * A mutation that a module of the runtime serves itself (persisted queries): the module ships the field and its result union in a
 * schema fragment, and the runtime runs [invoke] in the transaction of a mutation and turns the API exceptions in [errors] into
 * members of the union. The result is an [ApiErrorValue] for a member of the union that is not an entity.
 */
interface RuntimeMutation {
    /** The field of `Mutation`. */
    val field: String

    /** The error types of the result union, e.g. `ValidationFailed`. */
    val errors: List<String>

    /** Runs the mutation. */
    fun invoke(env: DataFetchingEnvironment): Any
}
