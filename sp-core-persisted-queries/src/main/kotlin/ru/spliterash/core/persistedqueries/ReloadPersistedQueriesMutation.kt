package ru.spliterash.core.persistedqueries

import graphql.schema.DataFetchingEnvironment
import ru.spliterash.core.graphql.ApiErrorValue
import ru.spliterash.core.graphql.RuntimeMutation

/** `reloadPersistedQueries`. */
class ReloadPersistedQueriesMutation(private val queries: () -> PersistedQueries) : RuntimeMutation {
    override val field = "reloadPersistedQueries"
    override val errors = listOf("ValidationFailed")

    override fun invoke(env: DataFetchingEnvironment): Any = ApiErrorValue("PersistedQueriesReloaded", mapOf("count" to queries().reload()))
}
