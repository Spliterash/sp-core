package ru.spliterash.core.templates

import graphql.schema.DataFetchingEnvironment
import ru.spliterash.core.graphql.ApiErrorValue
import ru.spliterash.core.graphql.RuntimeMutation
import java.util.UUID

/** `bulkApplyTemplates(input: { items })`. */
class BulkApplyTemplatesMutation(private val applier: TemplateApplier) : RuntimeMutation {
    override val field = "bulkApplyTemplates"
    override val errors = listOf("BulkFailed")

    override fun invoke(env: DataFetchingEnvironment): Any {
        @Suppress("UNCHECKED_CAST")
        val items = env.getArgument<Map<String, Any?>>("input")!!["items"] as List<Map<String, String>>
        val requests = items.map { UUID.fromString(it.getValue("instanceId")) to it.getValue("fingerprint") }
        return ApiErrorValue("TemplatesApplied", mapOf("items" to applier.applyAll(requests).map(::applied)))
    }
}
