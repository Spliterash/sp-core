package ru.spliterash.core.persistedqueries

import graphql.schema.DataFetchingEnvironment
import ru.spliterash.core.graphql.ApiErrorValue
import ru.spliterash.core.graphql.RuntimeMutation

/** `uploadPersistedQueries(queries: [PersistedQueryInput!]!)`. */
class UploadPersistedQueriesMutation(private val queries: () -> PersistedQueries) : RuntimeMutation {
    override val field = "uploadPersistedQueries"
    override val errors = listOf("ValidationFailed")

    override fun invoke(env: DataFetchingEnvironment): Any {
        val raw: List<Map<String, String>> = env.getArgument("queries") ?: emptyList()
        val items = raw.map { PersistedQueryItem(it.getValue("hash"), it.getValue("query")) }
        return ApiErrorValue("PersistedQueriesUploaded", mapOf("added" to queries().upload(items), "total" to items.size))
    }
}

/** `reloadPersistedQueries`. */
class ReloadPersistedQueriesMutation(private val queries: () -> PersistedQueries) : RuntimeMutation {
    override val field = "reloadPersistedQueries"
    override val errors = listOf("ValidationFailed")

    override fun invoke(env: DataFetchingEnvironment): Any = ApiErrorValue("PersistedQueriesReloaded", mapOf("count" to queries().reload()))
}
