package ru.spliterash.core.graphql.api

/**
 * A property of an entity or JSON class as the runtime needs it. [read] is a generated reader, so no reflection is involved;
 * [typeName] is the GraphQL name of an enum, entity or JSON type, or of the scalar.
 */
class ApiField<E : Any>(
    val name: String,
    val kind: ApiKind,
    val typeName: String,
    val nullable: Boolean,
    val list: Boolean,
    val input: Boolean,
    /** Marked `@Restricted`: read and written only with the field permissions. */
    val restricted: Boolean,
    /** An id in JSON marked `@EntityReference`: the entity it points to and the output field that gives that entity. */
    val refTarget: String? = null,
    val refField: String? = null,
    val read: (E) -> Any?,
)
