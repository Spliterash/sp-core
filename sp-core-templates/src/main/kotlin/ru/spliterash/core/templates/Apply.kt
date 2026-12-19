package ru.spliterash.core.templates

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import ru.spliterash.core.annotations.ApiException
import ru.spliterash.core.annotations.BulkItemFailure
import ru.spliterash.core.annotations.NotFoundException
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.VersionConflictException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.graphql.MutationSupport
import ru.spliterash.core.graphql.Perms
import ru.spliterash.core.graphql.api.ApiField
import ru.spliterash.core.graphql.api.ApiKind
import ru.spliterash.core.meta.MetaEntity
import ru.spliterash.core.meta.MetaService
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

enum class ConflictResolve { UNLINK, DELETE }

/** The choice of a caller for one item of the plan. */
class ItemChoice(
    val key: String,
    val skip: Boolean = false,
    val overwriteFields: List<String> = emptyList(),
    val takeover: Boolean = false,
    val resolve: ConflictResolve? = null,
)

class TemplateApplied(val created: Int, val updated: Int, val deleted: Int, val skipped: List<String>, val instance: TemplateInstance)

/** Applies a plan: the writes go through the CRUD of the entities (rules, hooks, constraints, events), all in the transaction of the caller. */
class TemplateApplier(
    private val entityManager: EntityManager,
    private val store: TemplateStore,
    private val planner: TemplatePlanner,
    private val support: MutationSupport,
    private val metas: MetaService,
    private val templated: TemplatedService,
    private val clock: Clock,
    private val meters: MeterRegistry?,
) {
    private val api get() = store.apiRegistry

    private fun instanceOf(id: UUID): TemplateInstance {
        val instance = entityManager.find(TemplateInstance::class.java, id, LockModeType.PESSIMISTIC_WRITE) ?: throw NotFoundException("TemplateInstance", id)
        return instance
    }

    /** The plan of an instance, for a caller who may apply it; reads only. */
    fun preview(instanceId: UUID): Plan {
        val instance = entityManager.find(TemplateInstance::class.java, instanceId) ?: throw NotFoundException("TemplateInstance", instanceId)
        val info = store.registry[instance.template]
        support.requireGrant(Perms.of<Any>(info.instanceName, "actions.apply"))
        support.check(Perms.of<Any>(info.instanceName, "actions.apply"), instance)
        return timed(info, "plan") { planner.plan(instance) }
    }

    private fun <T> timed(info: TemplateInfo, metric: String, block: () -> T): T {
        val sample = meters?.let { Timer.start(it) }
        var outcome = "success"
        try {
            return block()
        } catch (e: ApiException) {
            outcome = "rejected"
            throw e
        } catch (e: RuntimeException) {
            outcome = "error"
            throw e
        } finally {
            sample?.stop(Timer.builder("sp.template.$metric").tag("template", info.name).tag("outcome", outcome).register(meters!!))
        }
    }

    fun apply(instanceId: UUID, fingerprint: String, choices: List<ItemChoice>): TemplateApplied {
        val instance = instanceOf(instanceId)
        val info = store.registry[instance.template]
        support.requireGrant(Perms.of<Any>(info.instanceName, "actions.apply"))
        support.check(Perms.of<Any>(info.instanceName, "actions.apply"), instance)
        return timed(info, "apply") { applyChecked(instance, info, fingerprint, choices) }
    }

    private fun applyChecked(instance: TemplateInstance, info: TemplateInfo, fingerprint: String, choices: List<ItemChoice>): TemplateApplied {
        val plan = planner.plan(instance)
        if (plan.fingerprint != fingerprint) throw VersionConflictException(info.instanceName, instance.id, instance.version)
        val byKey = choices.associateBy { it.key }
        validate(plan, choices)

        var created = 0
        var updated = 0
        var deleted = 0
        val skipped = ArrayList<String>()
        val made = HashMap<String, Any>()
        ApplyContext.run {
            for (item in plan.items) {
                val choice = byKey[item.key]
                val work = plan.work[item.key]
                if (choice?.skip == true) {
                    skipped += item.key
                    continue
                }
                guard(item.key) {
                    when (item.action) {
                        PlanAction.CREATE -> { made[item.key] = create(instance, item, work!!, plan, made); created++ }
                        PlanAction.UPDATE, PlanAction.SKIP -> if (update(instance, item, work!!, plan, made, choice)) updated++
                        PlanAction.DELETE -> { delete(item, work!!); deleted++ }
                        PlanAction.EXCLUDED -> Unit
                        PlanAction.CONFLICT -> when {
                            choice?.takeover == true -> { takeover(instance, item, work!!); created++ }
                            choice?.resolve == ConflictResolve.UNLINK -> unlink(work!!)
                            choice?.resolve == ConflictResolve.DELETE -> { delete(item, work!!); deleted++ }
                            else -> skipped += item.key
                        }
                    }
                }
            }
            instance.status = if (skipped.isEmpty()) TemplateStatus.UP_TO_DATE else TemplateStatus.STALE
            instance.appliedAt = clock.instant()
            instance.appliedRevision = info.revision
            entityManager.flush()
        }
        store.invalidate(instance.id)
        return TemplateApplied(created, updated, deleted, skipped, instance)
    }

    /** Violations of an item are reported under its key. */
    private fun <T> guard(key: String, block: () -> T): T = try {
        block()
    } catch (e: ValidationFailedException) {
        throw ValidationFailedException(e.violations.map { it.copy(path = listOf("items", key) + it.path) })
    }

    private fun validate(plan: Plan, choices: List<ItemChoice>) {
        val problems = ArrayList<Violation>()
        val items = plan.items.associateBy { it.key }
        for ((index, choice) in choices.withIndex()) {
            fun bad(field: String, message: String) { problems += Violation(listOf("items", index.toString(), field), "inapplicable", message) }
            val item = items[choice.key]
            if (item == null) { problems += Violation(listOf("items", index.toString(), "key"), "unknown", "the plan has no item ${choice.key}"); continue }
            if (choice.overwriteFields.isNotEmpty()) {
                if (item.action != PlanAction.UPDATE && item.action != PlanAction.SKIP) bad("overwriteFields", "only an item that changes an existing entity has fields to overwrite")
                else choice.overwriteFields.filter { f -> item.changes.none { it.field == f && it.overridden } }.forEach { bad("overwriteFields", "$it is not an overridden change of the item") }
            }
            if (choice.takeover && !(item.action == PlanAction.CONFLICT && (item.reason == ConflictReason.SLOT_UNMANAGED || item.reason == ConflictReason.SLOT_FOREIGN))) bad("takeover", "only an occupied place can be taken over")
            if (choice.resolve != null && item.reason != ConflictReason.DELETE_OVERRIDDEN) bad("resolve", "only a deletion of an overridden entity can be resolved")
        }
        if (problems.isNotEmpty()) throw ValidationFailedException(problems)
    }

    // ---- the writes

    private fun descriptor(type: String) = api.entity(type)

    private fun argument(descriptor: ru.spliterash.core.graphql.api.ApiDescriptor<*>, args: MutableMap<String, Any?>, property: String, value: Any?, template: String) {
        val field: ApiField<*> = descriptor.fields.firstOrNull { it.name == property } ?: throw TemplateGraphException(template, "${descriptor.name} has no property $property")
        if (!field.input) throw TemplateGraphException(template, "${descriptor.name}.$property is not an @Input, a template cannot set it")
        val name = if (field.kind == ApiKind.ENTITY) property + "Id" else property
        args[name] = when {
            value == null -> null
            field.kind == ApiKind.ENTITY -> Props.idOf(value).toString()
            value is UUID -> value.toString()
            value is Enum<*> -> value.name
            value is String || value is Number || value is Boolean || value is Instant || value is Duration -> value
            else -> store.mapper.treeToValue(inputShape(tree(value)), Any::class.java)
        }
    }

    /** Each element is its own root: a polymorphic element of a raw list loses its `@type` otherwise. */
    private fun tree(value: Any): tools.jackson.databind.JsonNode =
        if (value is Collection<*>) store.mapper.createArrayNode().also { out -> value.forEach { out.add(store.mapper.valueToTree<tools.jackson.databind.JsonNode>(it)) } } else store.mapper.valueToTree(value)

    /** Stored JSON tags a polymorphic value with `@type`; the API input spells the variant as the single key of an object (`@oneOf`). */
    private fun inputShape(node: tools.jackson.databind.JsonNode): tools.jackson.databind.JsonNode = when {
        node.isArray -> store.mapper.createArrayNode().also { out -> node.forEach { out.add(inputShape(it)) } }
        node.isObject -> {
            val body = store.mapper.createObjectNode()
            node.properties().forEach { (k, v) -> if (k != "@type") body.set(k, inputShape(v)) }
            node.get("@type")?.let { store.mapper.createObjectNode().also { out -> out.set(it.asString(), body) } } ?: body
        }
        else -> node
    }

    private fun create(instance: TemplateInstance, item: PlanItem, work: Work, plan: Plan, made: Map<String, Any>): Any {
        val node = work.node!!
        val descriptor = descriptor(item.type)
        val args = LinkedHashMap<String, Any?>()
        for ((p, v) in node.values) argument(descriptor, args, p, resolve(instance, v, made), instance.template)
        val entity = api.crud.getValue(item.type).create(args)
        link(entity, instance, node.key)
        for (meta in node.metas.values) metas.attach(templated.newMeta(meta, instance, entity))
        return entity
    }

    private fun resolve(instance: TemplateInstance, value: NodeValue, made: Map<String, Any>): Any? =
        when (value) {
            is NodeValue.NodeRef -> made[value.key] ?: planner.resolve(instance, value)
            is NodeValue.Derived -> value.transform(made[value.key] ?: planner.resolve(instance, NodeValue.NodeRef(value.key))!!)
            else -> planner.resolve(instance, value)
        }

    private fun link(entity: Any, instance: TemplateInstance, key: String, overrides: List<String> = emptyList()) {
        val link = Props.linkOrCreate(entity)
        link.instance = instance
        link.key = key
        link.overrides = overrides.distinct().sorted()
    }

    private fun update(instance: TemplateInstance, item: PlanItem, work: Work, plan: Plan, made: Map<String, Any>, choice: ItemChoice?): Boolean {
        val node = work.node!!
        val entity = work.entity!!
        val link = Props.link(entity)!!
        val overwrite = choice?.overwriteFields.orEmpty().toSet()
        val writable = item.changes.filter { !it.overridden || it.field in overwrite }
        if (writable.isEmpty()) return false
        val descriptor = descriptor(item.type)
        val args = LinkedHashMap<String, Any?>()
        for (change in writable.filter { it.field in node.values }) argument(descriptor, args, change.field, resolve(instance, node.values.getValue(change.field), made), instance.template)
        if (args.isNotEmpty()) api.crud.getValue(item.type).update(Props.idOf(entity)!!, (entity as ru.spliterash.core.data.entity.BaseEntity).version, args)
        for ((type, meta) in node.metas) {
            val field = planner.metaField(type.java)
            val row = work.metas[type.java]
            if (row == null) {
                if (writable.any { it.field == field }) metas.attach(templated.newMeta(meta, instance, entity))
                continue
            }
            val own = writable.filter { it.field.startsWith("$field.") }
            if (own.isEmpty()) continue
            for (change in own) Props.set(row, change.field.substringAfter('.'), planner.resolve(instance, meta.values.getValue(change.field.substringAfter('.'))))
            @Suppress("UNCHECKED_CAST")
            metas.update(row as MetaEntity<*>)
        }
        link.overrides = link.overrides - overwrite
        return true
    }

    private fun delete(item: PlanItem, work: Work) {
        val entity = work.entity!!
        api.crud.getValue(item.type).delete(Props.idOf(entity)!!, (entity as ru.spliterash.core.data.entity.BaseEntity).version)
    }

    private fun unlink(work: Work) {
        val link = Props.link(work.entity!!)!!
        link.instance = null
        link.key = null
        link.overrides = emptyList()
    }

    /** The occupant keeps its values; what differs from the node becomes an override. A foreign occupant needs the right on its instance too. */
    private fun takeover(instance: TemplateInstance, item: PlanItem, work: Work) {
        val occupant = work.occupant!!
        val previous = Props.unproxy(Props.link(occupant)?.instance) as? TemplateInstance
        if (previous != null) {
            val permission = Perms.of<Any>(store.registry[previous.template].instanceName, "actions.apply")
            support.requireGrant(permission)
            support.check(permission, previous)
            previous.excludedKeys = (previous.excludedKeys + Props.link(occupant)!!.key!!).distinct().sorted()
        }
        link(occupant, instance, item.key, work.occupantDiffers)
    }

    // ---- many at once

    /** Applies every instance with the default choice; one failure fails them all, the others are rolled back with it. */
    fun applyAll(requests: List<Pair<UUID, String>>): List<TemplateApplied> {
        val failures = ArrayList<BulkItemFailure>()
        val results = requests.mapNotNull { (id, fingerprint) ->
            try {
                apply(id, fingerprint, emptyList())
            } catch (e: ApiException) {
                failures += BulkItemFailure(id, e)
                null
            }
        }
        support.requireNoFailures(failures)
        return results
    }
}
