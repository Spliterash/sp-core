package ru.spliterash.core.annotations

/** The CRUD mutations an [Api] entity exposes. A mutation that is not listed does not exist in the schema. */
public enum class ApiMutation {
    /** `createX(input)`. */
    CREATE,

    /** `updateX(id, expectedVersion, input)`. */
    UPDATE,

    /** `deleteX(id, expectedVersion)`. */
    DELETE,
}

/**
 * Marks an entity as part of the GraphQL API: its type, root queries, filter, order and the listed mutations are generated.
 *
 * @property name GraphQL type name; empty means the simple class name.
 * @property plural root list query name; empty means the English plural of the lower camel type name.
 * @property mutations the CRUD mutations to generate; none by default (read-only entity).
 * @property bulk also generate `bulkUpdateX` (needs [ApiMutation.UPDATE]).
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class Api(
    val name: String = "",
    val plural: String = "",
    val mutations: Array<ApiMutation> = [],
    val bulk: Boolean = false,
)
