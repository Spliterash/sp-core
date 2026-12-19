package ru.spliterash.core.templates

import graphql.schema.DataFetcher
import graphql.schema.DataFetchingEnvironment
import graphql.schema.idl.RuntimeWiring
import jakarta.persistence.EntityManager
import org.springframework.graphql.execution.RuntimeWiringConfigurer
import ru.spliterash.core.annotations.NotFoundException
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.read.ReadTransactions
import ru.spliterash.core.graphql.ApiErrorValue
import ru.spliterash.core.graphql.MutationSupport
import ru.spliterash.core.graphql.Perms
import ru.spliterash.core.graphql.RuntimeMutation
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.api.CustomConnection
import ru.spliterash.core.graphql.api.CustomConnectionProvider
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.UUID

/** One field of the link of an entity with its template, as the API shows it. */
class TemplateFieldState(val field: String, val value: String?, val overridden: Boolean, val reversible: Boolean)

/** `templateLink` of a generated entity. */
class TemplateLinkView(val instance: Any?, val key: String, val overrides: List<String>, val fields: List<TemplateFieldState>)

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
        val readable = policy.allows(Perms.read(info.instanceName), instance)
        val node = store.graph(instance)[link!!.key!!]
        val fields = ArrayList<TemplateFieldState>()
        if (node != null) {
            for ((property, value) in node.values) fields += TemplateFieldState(property, store.json(planner.resolve(instance, value)).toString(), property in link.overrides, property in node.bindings)
            for ((type, meta) in node.metas) {
                val field = planner.metaField(type.java)
                fields += TemplateFieldState(field, null, field in link.overrides, false)
                for ((property, value) in meta.values) fields += TemplateFieldState("$field.$property", store.json(planner.resolve(instance, value)).toString(), "$field.$property" in link.overrides, property in meta.bindings)
            }
        }
        TemplateLinkView(if (readable) instance else null, link.key!!, link.overrides, fields)
    }
}

/** `generated<Type>s` of an instance: what the template made, by key, loaded for a batch of instances with one query per type. */
class TemplateConnections(private val store: TemplateStore, private val entityManager: EntityManager, private val descriptors: List<ApiDescriptor<*>>) : CustomConnectionProvider {
    // The registry reads this while it is built, so the names come from the descriptors, not from the registry.
    override val connections: List<CustomConnection> by lazy {
        store.registry.templates.values.flatMap { info ->
            info.generates.mapNotNull { type ->
                val entity = descriptors.firstOrNull { it.entityClass == type.java } ?: return@mapNotNull null
                CustomConnection(info.instanceName, "generated" + entity.plural.replaceFirstChar { it.uppercase() }, entity.name) { parents -> load(type.java, parents.map { Props.idOf(it)!! }) }
            }
        }
    }

    private fun load(type: Class<*>, ids: List<UUID>): Map<UUID, List<Any>> {
        val link = Props.linkName(type)!!
        val cb = entityManager.criteriaBuilder
        @Suppress("UNCHECKED_CAST")
        val query = cb.createQuery(type as Class<Any>)
        val root = query.from(type)
        query.select(root).where(root.get<Any>(link).get<Any>("instance").get<UUID>("id").`in`(ids)).orderBy(cb.asc(root.get<Any>(link).get<String>("key")))
        return entityManager.createQuery(query).resultList.groupBy { Props.idOf(Props.link(it)!!.instance)!! }
    }
}

private val applyErrors = listOf("NotFound", "ValidationFailed", "VersionConflict", "HasReferences")

private fun applied(r: TemplateApplied) = ApiErrorValue("TemplateApplied", mapOf("created" to r.created, "updated" to r.updated, "deleted" to r.deleted, "skipped" to r.skipped, "instance" to r.instance))

/** `applyTemplate(instanceId, fingerprint, items)`. */
class ApplyTemplateMutation(private val applier: TemplateApplier) : RuntimeMutation {
    override val field = "applyTemplate"
    override val errors = applyErrors

    override fun invoke(env: DataFetchingEnvironment): Any {
        val items = env.getArgument<List<Map<String, Any?>>>("items").orEmpty().map {
            @Suppress("UNCHECKED_CAST")
            ItemChoice(
                it["key"] as String, it["skip"] as Boolean? ?: false, (it["overwriteFields"] as List<String>?).orEmpty(), it["takeover"] as Boolean? ?: false,
                (it["resolve"] as String?)?.let(ConflictResolve::valueOf),
            )
        }
        return applied(applier.apply(UUID.fromString(env.getArgument("instanceId")), env.getArgument("fingerprint")!!, items))
    }
}

/** `bulkApplyTemplates(items)`. */
class BulkApplyTemplatesMutation(private val applier: TemplateApplier) : RuntimeMutation {
    override val field = "bulkApplyTemplates"
    override val errors = listOf("BulkFailed")

    override fun invoke(env: DataFetchingEnvironment): Any {
        val requests = env.getArgument<List<Map<String, String>>>("items").orEmpty().map { UUID.fromString(it.getValue("instanceId")) to it.getValue("fingerprint") }
        return ApiErrorValue("TemplatesApplied", mapOf("items" to applier.applyAll(requests).map(::applied)))
    }
}

/** `restoreTemplateKeys(instanceId, expectedVersion, keys)`: the keys are planned again. */
class RestoreTemplateKeysMutation(private val entityManager: EntityManager, private val store: TemplateStore, private val support: MutationSupport) : RuntimeMutation {
    override val field = "restoreTemplateKeys"
    override val errors = listOf("NotFound", "ValidationFailed", "VersionConflict")

    override fun invoke(env: DataFetchingEnvironment): Any {
        val id = UUID.fromString(env.getArgument("instanceId"))
        val instance = entityManager.find(TemplateInstance::class.java, id) ?: throw NotFoundException("TemplateInstance", id)
        val permission = Perms.of<Any>(store.registry[instance.template].instanceName, "update")
        support.requireGrant(permission)
        support.check(permission, instance)
        support.checkVersion(instance.javaClass.simpleName, id, instance.version, env.getArgument("expectedVersion")!!)
        val keys = env.getArgument<List<String>>("keys").orEmpty()
        val unknown = keys.withIndex().filter { it.value !in instance.excludedKeys }
        if (unknown.isNotEmpty()) throw ValidationFailedException(unknown.map { Violation(listOf("keys", it.index.toString()), "TEMPLATE_KEY_NOT_EXCLUDED", "${it.value} is not excluded") })
        instance.excludedKeys = instance.excludedKeys - keys.toSet()
        store.invalidate(id)
        entityManager.flush()
        return ApiErrorValue("TemplateKeysRestored", mapOf("instance" to instance))
    }
}
