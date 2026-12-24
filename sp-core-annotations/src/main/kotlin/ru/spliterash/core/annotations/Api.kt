package ru.spliterash.core.annotations

/**
 * Marks an entity as part of the GraphQL API: its type, root queries, filter, order and the listed mutations are generated.
 *
 * @property name GraphQL type name; empty means the simple class name.
 * @property plural root list query name; empty means the English plural of the lower camel type name.
 * @property mutations the CRUD mutations to generate; none by default (read-only entity).
 * @property bulk also generate `bulkUpdateX` (needs [ApiMutation.UPDATE]).
 * @property subscribe also generate the subscription `onX(filter, kinds)`: every committed change of the entity is then published.
 * @property principal the record of the caller: its id is `$currentAccountId`, and `accountOrders` without `accountId` is the caller's own. One entity at most.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class Api(
    val name: String = "",
    val plural: String = "",
    val mutations: Array<ApiMutation> = [],
    val bulk: Boolean = false,
    val subscribe: Boolean = false,
    val principal: Boolean = false,
)
