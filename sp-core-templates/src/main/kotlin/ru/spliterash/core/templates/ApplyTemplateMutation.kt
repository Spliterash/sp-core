package ru.spliterash.core.templates

import graphql.schema.DataFetchingEnvironment
import ru.spliterash.core.graphql.RuntimeMutation
import java.util.UUID

/** `applyTemplate(input: { instanceId, fingerprint, items })`. */
class ApplyTemplateMutation(private val applier: TemplateApplier) : RuntimeMutation {
    override val field = "applyTemplate"
    override val errors = applyErrors

    override fun invoke(env: DataFetchingEnvironment): Any {
        val input = env.getArgument<Map<String, Any?>>("input")!!
        @Suppress("UNCHECKED_CAST")
        val items = (input["items"] as List<Map<String, Any?>>?).orEmpty().map {
            ItemChoice(
                it["key"] as String, it["skip"] as Boolean? ?: false, (it["overwriteFields"] as List<String>?).orEmpty(), it["takeover"] as Boolean? ?: false,
                (it["resolve"] as String?)?.let(ConflictResolve::valueOf),
            )
        }
        return applied(applier.apply(UUID.fromString(input["instanceId"] as String), input["fingerprint"] as String, items))
    }
}
