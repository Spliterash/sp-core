package ru.spliterash.core.templates

import jakarta.persistence.EntityManager
import ru.spliterash.core.graphql.ManifestEntity
import tools.jackson.databind.JsonNode
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

enum class PlanAction { CREATE, UPDATE, DELETE, SKIP, EXCLUDED, CONFLICT }

enum class ConflictReason { DELETE_OVERRIDDEN, SLOT_UNMANAGED, SLOT_FOREIGN, REFERENCE_MISSING }

/** A field of the plan: the values are JSON text. [overridden] fields are not written unless the caller asks. */
class FieldChange(val field: String, val from: String, val to: String, val overridden: Boolean)

class PlanItem(
    val key: String,
    val type: String,
    val id: UUID?,
    val action: PlanAction,
    val reason: ConflictReason?,
    val occupantId: UUID?,
    val changes: List<FieldChange>,
)

/** What apply needs of a node besides what the caller sees. */
internal class Work(val node: Node?, val entity: Any?, val occupant: Any?, val metas: Map<Class<*>, Any>, val occupantDiffers: List<String> = emptyList())

class Plan internal constructor(
    val instance: TemplateInstance,
    val fingerprint: String,
    val items: List<PlanItem>,
    val unchangedCount: Int,
    internal val work: Map<String, Work>,
    internal val resolved: Map<NodeValue.Lookup, Any?>,
)

/**
 * Compares the desired graph with the data. Reads only: every query is per type of entity, never per node, so the number of
 * statements does not depend on the size of the graph.
 */
class TemplatePlanner(private val entityManager: EntityManager, private val store: TemplateStore) {
    private val manifest get() = store.apiRegistry.manifest

    internal fun metaInfo(type: Class<*>): ManifestEntity = manifest.entities.first { it.className == type.name }

    /** The meta classes of the entity class [holder]. */
    internal fun metasOf(holder: Class<*>): List<Class<*>> {
        val name = manifest.entities.first { it.className == holder.name }.name
        return manifest.entities.filter { it.meta?.holder == name }.map { store.apiRegistry.entity(it.name).entityClass }
    }

    internal fun findAny(type: Class<*>, criteria: List<Map<String, Any?>>): List<Any> {
        if (criteria.isEmpty()) return emptyList()
        val cb = entityManager.criteriaBuilder
        @Suppress("UNCHECKED_CAST")
        val query = cb.createQuery(type as Class<Any>)
        val root = query.from(type)
        val ors = criteria.map { c -> cb.and(*c.map { (k, v) -> if (v == null) cb.isNull(root.get<Any>(k)) else cb.equal(root.get<Any>(k), v) }.toTypedArray()) }
        query.select(root).where(cb.or(*ors.toTypedArray()))
        return entityManager.createQuery(query).resultList
    }

    private fun same(a: Any?, b: Any?) = store.json(a) == store.json(b)

    fun plan(instance: TemplateInstance): Plan {
        val info = store.registry[instance.template]
        val graph = store.graph(instance)
        val settings = store.settingsRow(info)

        val linked = info.generates.flatMap { store.linked(instance, it.java).entries }.associate { it.key to it.value }
        val metaTypes = info.generates.flatMap { metasOf(it.java) }.distinct()
        val metaRows: Map<Class<*>, Map<UUID, Any>> = if (linked.isEmpty()) emptyMap() else metaTypes.associateWith { type ->
            val cb = entityManager.criteriaBuilder
            @Suppress("UNCHECKED_CAST")
            val query = cb.createQuery(type as Class<Any>)
            val root = query.from(type)
            query.select(root).where(root.get<Any>("holder").get<UUID>("id").`in`(linked.values.map { Props.idOf(it) }))
            entityManager.createQuery(query).resultList.associateBy { Props.idOf(Props.get(it, "holder"))!! }
        }

        val lookups = graph.nodes.flatMap { n -> n.values.values + n.metas.values.flatMap { it.values.values } }.filterIsInstance<NodeValue.Lookup>().distinct()
        val resolved: Map<NodeValue.Lookup, Any?> = lookups.groupBy { it.type }.flatMap { (type, list) ->
            val rows = findAny(type.java, list.map { it.criteria })
            list.map { l -> l to rows.firstOrNull { row -> l.criteria.all { (k, v) -> same(Props.get(row, k), v) } } }
        }.toMap()

        fun concrete(v: NodeValue?): Any? = when (v) {
            null -> null
            is NodeValue.Literal -> v.value
            is NodeValue.Lookup -> resolved[v]
            is NodeValue.NodeRef -> "ref:${v.key}"
            is NodeValue.Derived -> linked[v.key]?.let(v.transform) ?: "ref:${v.key}"
        }
        fun missing(node: Node) = (node.values.values + node.metas.values.flatMap { it.values.values }).any { it is NodeValue.Lookup && resolved[it] == null }

        val slotNodes = graph.nodes.filter { it.key !in linked && it.key !in instance.excludedKeys && it.matchBy.isNotEmpty() && !missing(it) }
        val slotCriteria = slotNodes.associateWith { n -> n.matchBy.associateWith { p -> concrete(n.values[p]) } }
        val occupants = slotNodes.groupBy { it.type }.flatMap { (type, nodes) ->
            val rows = findAny(type.java, nodes.map { slotCriteria.getValue(it) })
            nodes.map { n -> n to rows.firstOrNull { row -> slotCriteria.getValue(n).all { (k, v) -> same(Props.get(row, k), v) } } }
        }.toMap()

        fun desired(v: NodeValue): JsonNode = store.json(concrete(v))
        fun current(entity: Any, property: String): JsonNode {
            val value = Props.get(entity, property)
            val linkKey = (Props.unproxy(value))?.takeIf { it is ru.spliterash.core.data.entity.BaseEntity && Props.linkName(Props.typeOf(it)) != null }?.let { Props.link(it)?.key }
            return if (linkKey != null) store.json("ref:$linkKey") else store.json(value)
        }

        val items = ArrayList<PlanItem>()
        val work = LinkedHashMap<String, Work>()
        var unchanged = 0
        for (node in graph.nodes) {
            val typeName = metaTypeName(node.type.java)
            val entity = linked[node.key]?.takeIf { Props.typeOf(it) == node.type.java }
            if (entity == null) {
                val occupant = occupants[node]
                val owner = occupant?.let { Props.link(it)?.instance }
                when {
                    node.key in instance.excludedKeys -> items += PlanItem(node.key, typeName, null, PlanAction.EXCLUDED, null, null, emptyList())
                    missing(node) -> items += PlanItem(node.key, typeName, null, PlanAction.CONFLICT, ConflictReason.REFERENCE_MISSING, null, emptyList())
                    occupant != null -> {
                        work[node.key] = Work(node, null, occupant, emptyMap(), node.values.filter { (p, v) -> desired(v) != current(occupant, p) }.keys.toList())
                        items += PlanItem(node.key, typeName, null, PlanAction.CONFLICT, if (owner == null) ConflictReason.SLOT_UNMANAGED else ConflictReason.SLOT_FOREIGN, Props.idOf(occupant), emptyList())
                    }
                    else -> {
                        work[node.key] = Work(node, null, null, emptyMap())
                        val changes = node.values.map { (p, v) -> FieldChange(p, "null", desired(v).toString(), false) } +
                            node.metas.keys.map { FieldChange(metaField(it.java), "absent", "present", false) }
                        items += PlanItem(node.key, typeName, null, PlanAction.CREATE, null, null, changes)
                    }
                }
                continue
            }
            val overrides = Props.link(entity)!!.overrides.toSet()
            val metas = metaRows.mapNotNull { (type, rows) -> rows[Props.idOf(entity)]?.let { type to it } }.toMap()
            work[node.key] = Work(node, entity, null, metas)
            if (missing(node)) {
                items += PlanItem(node.key, typeName, Props.idOf(entity), PlanAction.CONFLICT, ConflictReason.REFERENCE_MISSING, null, emptyList())
                continue
            }
            val changes = ArrayList<FieldChange>()
            for ((p, v) in node.values) {
                val want = desired(v)
                val have = current(entity, p)
                if (want != have) changes += FieldChange(p, have.toString(), want.toString(), p in overrides)
            }
            for ((type, meta) in node.metas) {
                val field = metaField(type.java)
                val row = metas[type.java]
                if (row == null) changes += FieldChange(field, "absent", "present", field in overrides)
                else for ((p, v) in meta.values) {
                    val want = desired(v)
                    val have = store.json(Props.get(row, p))
                    if (want != have) changes += FieldChange("$field.$p", have.toString(), want.toString(), "$field.$p" in overrides)
                }
            }
            val action = when {
                changes.isEmpty() -> null
                changes.all { it.overridden } -> PlanAction.SKIP
                else -> PlanAction.UPDATE
            }
            if (action == null) unchanged++ else items += PlanItem(node.key, typeName, Props.idOf(entity), action, null, null, changes)
        }
        for ((key, entity) in linked.entries.sortedByDescending { it.key }) {
            if (graph[key]?.type?.java == Props.typeOf(entity)) continue
            work[key] = Work(null, entity, null, emptyMap())
            val overridden = Props.link(entity)!!.overrides.isNotEmpty()
            items += PlanItem(key, metaTypeName(Props.typeOf(entity)), Props.idOf(entity), if (overridden) PlanAction.CONFLICT else PlanAction.DELETE, if (overridden) ConflictReason.DELETE_OVERRIDDEN else null, null, emptyList())
        }

        val fingerprint = fingerprint(instance, info, settings, linked, work, metaRows, resolved)
        return Plan(instance, fingerprint, items, unchanged, work, resolved)
    }

    /** The value of a node property for the entity of [instance]: the entity a lookup finds, the entity another node made. */
    internal fun resolve(instance: TemplateInstance, value: NodeValue): Any? = when (value) {
        is NodeValue.Literal -> value.value
        is NodeValue.Lookup -> findAny(value.type.java, listOf(value.criteria)).firstOrNull { row -> value.criteria.all { (k, v) -> same(Props.get(row, k), v) } }
            ?: throw TemplateGraphException(instance.template, "no ${value.type.simpleName} for ${value.criteria}")
        is NodeValue.NodeRef -> store.registry[instance.template].generates.firstNotNullOfOrNull { store.linked(instance, it.java)[value.key] }
            ?: throw TemplateGraphException(instance.template, "no entity for the node ${value.key}")
        is NodeValue.Derived -> value.transform(resolve(instance, NodeValue.NodeRef(value.key))!!)
    }

    private fun metaTypeName(type: Class<*>) = manifest.entities.firstOrNull { it.className == type.name }?.name ?: type.simpleName

    internal fun metaField(type: Class<*>): String = metaInfo(type).meta!!.field

    private fun fingerprint(
        instance: TemplateInstance,
        info: TemplateInfo,
        settings: TemplateSettings,
        linked: Map<String, Any>,
        work: Map<String, Work>,
        metaRows: Map<Class<*>, Map<UUID, Any>>,
        resolved: Map<NodeValue.Lookup, Any?>,
    ): String {
        val lines = sortedSetOf<String>()
        lines += "instance:${instance.id}:${instance.version}"
        lines += "settings:${settings.version}"
        lines += "revision:${info.revision}"
        lines += "excluded:${instance.excludedKeys.sorted().joinToString(",")}"
        for ((key, entity) in linked) lines += "entity:$key:${Props.typeOf(entity).name}:${Props.idOf(entity)}:${(entity as ru.spliterash.core.data.entity.BaseEntity).version}"
        for ((type, rows) in metaRows) for ((holder, meta) in rows) lines += "meta:${type.name}:$holder:${(meta as ru.spliterash.core.data.entity.BaseEntity).version}"
        for ((key, w) in work) w.occupant?.let { lines += "slot:$key:${Props.idOf(it)}:${(it as ru.spliterash.core.data.entity.BaseEntity).version}" }
        for ((lookup, row) in resolved) lines += "lookup:${lookup.type.qualifiedName}:${lookup.criteria.entries.sortedBy { it.key }.joinToString { it.key + "=" + store.json(it.value) }}:${row?.let { Props.idOf(it) }}"
        val digest = MessageDigest.getInstance("SHA-256").digest(lines.joinToString("\n").toByteArray())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }
}
