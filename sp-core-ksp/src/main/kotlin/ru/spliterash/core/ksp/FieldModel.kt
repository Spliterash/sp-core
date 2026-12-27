package ru.spliterash.core.ksp

/** A property of an entity, a JSON class or an error. */
data class FieldModel(
    val name: String,
    val type: TypeRef,
    val input: Boolean = false,
    /** `lateinit` or a constructor parameter without default: the client must send it on create. */
    val required: Boolean = false,
    val connection: String? = null,
    /** Whether `@Connection(restricted = true)` gates the generated connection behind `Parent.relations.<name>`. */
    val connectionRestricted: Boolean = false,
    /** GraphQL name of the entity an id in a JSON value refers to. */
    val refTarget: String? = null,
    val acyclic: Boolean = false,
    /** Name of the foreign key constraint of a to-one property. */
    val fkName: String? = null,
    /** Marked `@Restricted(READ_WRITE | READ)`: reading the field requires `fields.<name>.read` and the schema field is nullable. */
    val restrictedRead: Boolean = false,
    /** Marked `@Restricted(READ_WRITE | WRITE)` together with `@Input`: writing the field requires `fields.<name>.write`. */
    val restrictedWrite: Boolean = false,
    /** Marked `@Filterable`: a JSON list the filter input can look into. */
    val filterable: Boolean = false,
    /** The output field next to a [refTarget] id that gives the entity itself: `pack` for `packId`. */
    val refField: String? = null,
)
