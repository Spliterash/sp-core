package ru.spliterash.core.templates

import graphql.schema.DataFetcher
import graphql.schema.DataFetchingEnvironment
import graphql.schema.idl.RuntimeWiring
import jakarta.persistence.EntityManager
import org.springframework.graphql.execution.RuntimeWiringConfigurer
import ru.spliterash.core.data.read.ReadTransactions
import ru.spliterash.core.graphql.Perms
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.UUID

/** The part of the API that is not generated: the plan, the link of an entity, and the interface of the instances. */
class TemplateWiring(
    private val entityManager: EntityManager,
    private val store: TemplateStore,
    private val planner: TemplatePlanner,
    private val applier: TemplateApplier,
    private val reads: ReadTransactions,
    private val policy: AccessPolicy,
) : RuntimeWiringConfigurer {
    private val api get() = store.apiRegistry

    override fun configure(builder: RuntimeWiring.Builder) {
        builder.type("Query") { it.dataFetcher("templatePlan", DataFetcher { env -> reads.readOnly { applier.preview(UUID.fromString(env.getArgument("instanceId"))) } }) }
        builder.type("TemplateLink") { it.dataFetcher("fields", DataFetcher { env -> env.getSource<TemplateLinkView>()!!.fields }) }
        for (type in store.registry.templates.values.flatMap { it.generates }.distinct()) {
            val name = api.entityByClass[type.java]?.name ?: continue
            builder.type(name) { it.dataFetcher("templateLink", DataFetcher { env -> view(env) }) }
        }
    }

    // The instance of the link is a lazy reference of a session that is closed; one read of it per entity (ponytail: a data loader if lists of generated entities with templateLink get long).
    private fun view(env: DataFetchingEnvironment): TemplateLinkView? = reads.readOnly {
        val entity = Props.unproxy(env.getSource<Any>())!!
        val link = Props.link(entity)
        val instance = link?.instance?.let { entityManager.find(TemplateInstance::class.java, Props.idOf(it)) } ?: return@readOnly null
        val info = store.registry[instance.template]
        if (!policy.allows(Perms.read(info.instanceName), instance)) return@readOnly null
        val node = store.graph(instance)[link!!.key!!]
        val fields = ArrayList<TemplateFieldState>()
        if (node != null) {
            for ((property, value) in node.values) fields += TemplateFieldState(property, templateValue(instance, value), property in link.overrides, property in node.bindings)
            for ((type, meta) in node.metas) {
                val field = planner.metaField(type.java)
                fields += TemplateFieldState(field, null, field in link.overrides, false)
                for ((property, value) in meta.values) fields += TemplateFieldState("$field.$property", templateValue(instance, value), "$field.$property" in link.overrides, property in meta.bindings)
            }
        }
        TemplateLinkView(instance, link.key!!, link.overrides, fields)
    }

    /** Null when the template refers to a node that was unlinked or to a record that is gone. */
    private fun templateValue(instance: TemplateInstance, value: NodeValue): String? = try {
        store.json(planner.resolve(instance, value)).toString()
    } catch (_: TemplateGraphException) {
        null
    }
}
