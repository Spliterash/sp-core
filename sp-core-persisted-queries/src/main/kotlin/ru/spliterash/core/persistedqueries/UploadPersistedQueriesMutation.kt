package ru.spliterash.core.persistedqueries

import graphql.schema.DataFetchingEnvironment
import ru.spliterash.core.graphql.ApiErrorValue
import ru.spliterash.core.graphql.RuntimeMutation

/** `uploadPersistedQueries(input: { queries: [PersistedQueryInput!]! })`. */
class UploadPersistedQueriesMutation(private val queries: () -> PersistedQueries) : RuntimeMutation {
    override val field = "uploadPersistedQueries"
    override val errors = listOf("ValidationFailed")

    override fun invoke(env: DataFetchingEnvironment): Any {
        @Suppress("UNCHECKED_CAST")
        val raw = env.getArgument<Map<String, Any?>>("input")!!["queries"] as List<Map<String, String>>
        val items = raw.map { PersistedQueryItem(it.getValue("hash"), it.getValue("query")) }
        return ApiErrorValue("PersistedQueriesUploaded", mapOf("added" to queries().upload(items), "total" to items.size))
    }
}
