package ru.spliterash.core.graphql.api

/** How the arguments of a mutation reach [ActionOperation.invoke]; every mode but [RAW] is a single `input` argument (or none). */
enum class ActionInputMode {
    /** No arguments. */
    NONE,

    /** `input: <Object>!` is the only parameter of the action; the arguments are passed as they are. */
    DIRECT_INPUT,

    /** `input` holds the parameters of a global action. */
    WRAPPED,

    /** `input` holds `id`, `expectedVersion` and the parameters of an entity action. */
    ENTITY_WRAPPED,

    /** `input` holds `id`, `expectedVersion` and the fields of the object that is the only parameter `input` of an entity action. */
    ENTITY_FLATTENED_INPUT,

    /** The arguments are the ones of the mutation itself: `update<Meta>(<holder>Id, expectedVersion, input)`. */
    RAW,
}
