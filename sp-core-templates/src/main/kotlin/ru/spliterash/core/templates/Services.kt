package ru.spliterash.core.templates

import jakarta.persistence.EntityManager
import org.springframework.context.event.EventListener
import ru.spliterash.core.annotations.DomainErrorException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.graphql.MutationSupport
import ru.spliterash.core.graphql.Perms
import ru.spliterash.core.meta.MetaAttached
import ru.spliterash.core.meta.MetaDetached
import ru.spliterash.core.meta.MetaUpdated
import tools.jackson.core.JacksonException
import tools.jackson.databind.node.ObjectNode

/** Instances with generated entities that a person changed cannot be removed with them; the keys are what must be looked at. */
class TemplateConflictException(val keys: List<String>) : DomainErrorException("The generated entities have been changed by hand: ${keys.joinToString()}")

/** True while a template writes its own entities: those writes are not manual changes. */
object ApplyContext {
    private val depth = ThreadLocal.withInitial { 0 }

    val active: Boolean get() = depth.get() > 0

    fun <T> run(block: () -> T): T {
        depth.set(depth.get() + 1)
        try {
            return block()
        } finally {
            depth.set(depth.get() - 1)
        }
    }
}

/** Makes applied instances stale when what they were applied from changes. */
class TemplateStaleness(private val entityManager: EntityManager, private val store: TemplateStore) {
    fun paramsChanged(instance: TemplateInstance) {
        if (instance.status == TemplateStatus.UP_TO_DATE) instance.status = TemplateStatus.STALE
        instance.idOrNull?.let(store::invalidate)
    }

    /** The settings of a template changed: its applied instances are written through the ORM, so the audit shows them in the same group. */
    fun settingsChanged(settings: TemplateSettings) {
        markStale(settings.template, null)
        store.invalidateAll()
    }

    /** At startup: the instances applied by an older revision of the code. */
    fun revisionsChanged() {
        for (info in store.registry.templates.values) {
            markStale(info.name, info.revision)
        }
    }

    /** The applied instances of [template], those applied by a revision older than [revision] when it is given. */
    private fun markStale(template: String, revision: Int?) {
        val cb = entityManager.criteriaBuilder
        val query = cb.createQuery(TemplateInstance::class.java)
        val root = query.from(TemplateInstance::class.java)
        val where = mutableListOf(cb.equal(root.get<String>("templateColumn"), template), cb.equal(root.get<TemplateStatus>("status"), TemplateStatus.UP_TO_DATE))
        if (revision != null) where += cb.or(cb.isNull(root.get<Int>("appliedRevision")), cb.lessThan(root.get<Int>("appliedRevision"), revision))
        entityManager.createQuery(query.select(root).where(*where.toTypedArray())).resultList.forEach { it.status = TemplateStatus.STALE }
    }

    /** An instance of a template the code no longer has stops the application: it could never be applied or read. */
    fun requireKnownTemplates() {
        // Hibernate leaves out rows whose discriminator it does not know, so the check asks the database directly.
        val names = entityManager.unwrap(org.hibernate.Session::class.java).doReturningWork { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("select template from template_instance union select template from template_settings").use { rows ->
                    generateSequence { if (rows.next()) rows.getString(1) else null }.toList()
                }
            }
        }
        val unknown = names.filter { it !in store.registry.templates }
        check(unknown.isEmpty()) { "The database has instances or settings of templates the code does not know: ${unknown.sorted()}; known: ${store.registry.templates.keys.sorted()}" }
    }
}

/** Deleting an instance, with or without what it generated. */
class TemplateInstances(private val entityManager: EntityManager, private val store: TemplateStore, private val support: MutationSupport) {
    fun delete(instance: TemplateInstance, mode: TemplateDeleteMode) {
        val info = store.registry[instance.template]
        val generated = info.generates.flatMap { store.linked(instance, it.java).entries }.associate { it.key to it.value }
        ApplyContext.run {
            when (mode) {
                TemplateDeleteMode.UNLINK -> generated.values.forEach { clear(Props.link(it)!!) }
                TemplateDeleteMode.DELETE_GENERATED -> {
                    val changed = generated.filterValues { Props.link(it)!!.overrides.isNotEmpty() }.keys.sorted()
                    if (changed.isNotEmpty()) throw TemplateConflictException(changed)
                    // Against the order of the references of the graph: what refers to another node goes first.
                    val order = store.graph(instance).nodes.map { it.key }
                    generated.entries.sortedByDescending { order.indexOf(it.key) }.forEach { support.remove(it.value) }
                }
            }
            entityManager.flush()
            entityManager.remove(instance)
        }
    }

    private fun clear(link: TemplateLink) {
        link.instance = null
        link.key = null
        link.overrides = emptyList()
    }
}

/** Notes the changes a person makes to generated entities as overrides, so that applying the template does not undo them. */
class OverrideTracker(private val store: TemplateStore, private val planner: TemplatePlanner) {
    private fun target(entity: Any): Triple<TemplateLink, TemplateInstance, Node>? {
        val link = Props.link(entity) ?: return null
        val instance = Props.unproxy(link.instance) as? TemplateInstance ?: return null
        val node = store.graph(instance)[link.key ?: return null] ?: return null
        return Triple(link, instance, node)
    }

    private fun add(link: TemplateLink, names: Collection<String>) {
        if (names.isNotEmpty()) link.overrides = (link.overrides + names).distinct().sorted()
    }

    /** [changed] are the names of the properties an update changed. */
    fun updated(entity: Any, changed: List<String>) {
        if (ApplyContext.active) return
        val (link, _, node) = target(entity) ?: return
        add(link, changed.filter { it in node.managed })
    }

    /** The key of a deleted entity stays out of the next plan. */
    fun deleted(entity: Any) {
        if (ApplyContext.active) return
        val link = Props.link(entity) ?: return
        val instance = Props.unproxy(link.instance) as? TemplateInstance ?: return
        instance.excludedKeys = (instance.excludedKeys + (link.key ?: return)).distinct().sorted()
        store.invalidate(instance.id)
    }

    @EventListener
    fun on(event: MetaUpdated) {
        if (ApplyContext.active) return
        val meta = Props.unproxy(event.meta)!!
        val (link, _, node) = target(Props.unproxy(Props.get(meta, "holder"))!!) ?: return
        val field = planner.metaField(Props.typeOf(meta))
        val managed = node.metas.entries.firstOrNull { it.key.java == Props.typeOf(meta) }?.value?.let { it.values.keys + it.bindings.keys } ?: return
        add(link, event.changed.filter { it in managed }.map { "$field.$it" })
    }

    @EventListener
    fun on(event: MetaAttached) = presence(event.meta)

    @EventListener
    fun on(event: MetaDetached) = presence(event.meta)

    private fun presence(meta: Any) {
        if (ApplyContext.active) return
        val unproxied = Props.unproxy(meta)!!
        val (link, _, node) = target(Props.unproxy(Props.get(unproxied, "holder"))!!) ?: return
        if (node.metas.keys.none { it.java == Props.typeOf(unproxied) }) return
        add(link, listOf(planner.metaField(Props.typeOf(unproxied))))
    }
}

/** The actions of a generated entity: back to the template, away from it, or the other way round. */
class TemplatedService(
    private val entityManager: EntityManager,
    private val store: TemplateStore,
    private val planner: TemplatePlanner,
    private val support: MutationSupport,
    private val staleness: TemplateStaleness,
    private val metas: ru.spliterash.core.meta.MetaService,
) {
    private fun invalid(path: List<String>, code: String, message: String): Nothing = throw ValidationFailedException(listOf(Violation(path, code, message)))

    private fun linkOf(entity: Any): Triple<TemplateLink, TemplateInstance, Node> {
        val link = Props.link(entity)
        val instance = Props.unproxy(link?.instance) as? TemplateInstance ?: invalid(listOf("id"), "TEMPLATE_NOT_LINKED", "the entity is not generated by a template")
        val node = store.graph(instance)[link!!.key!!] ?: invalid(listOf("id"), "TEMPLATE_KEY_REMOVED", "the template no longer has the node ${link.key}")
        return Triple(link, instance, node)
    }

    /** The revert of several entities: one transaction, so one change group; a failure of any of them reverts none. */
    fun bulkRevert(type: Class<*>, typeName: String, args: Map<String, Any?>): Any {
        val permission = Perms.of<Any>(typeName, "actions.revertToTemplate")
        support.requireGrant(permission)
        @Suppress("UNCHECKED_CAST")
        val items = (args["items"] as List<Map<String, Any?>>).map { ru.spliterash.core.graphql.api.BulkItemRef(java.util.UUID.fromString(it["id"] as String), it["expectedVersion"] as Int) }
        support.checkBulkSize(items)
        @Suppress("UNCHECKED_CAST")
        val fields = args["fields"] as List<String>?
        val failures = ArrayList<ru.spliterash.core.annotations.BulkItemFailure>()
        val done = ArrayList<Any>()
        for (item in items) {
            try {
                @Suppress("UNCHECKED_CAST")
                val entity = support.load(type as Class<ru.spliterash.core.data.entity.BaseEntity>, typeName, item.id)
                support.check(permission, entity)
                support.checkVersion(typeName, item.id, entity.version, item.expectedVersion)
                revert(entity, fields)
                done += entity
            } catch (error: ru.spliterash.core.annotations.ApiException) {
                failures += ru.spliterash.core.annotations.BulkItemFailure(item.id, error)
            }
        }
        support.requireNoFailures(failures)
        support.flush()
        return ru.spliterash.core.graphql.api.BulkResult(typeName + "BulkUpdated", done)
    }

    /** Sets the fields (all the overridden ones when [fields] is null) back to what the parameters and the settings say. */
    fun revert(entity: Any, fields: List<String>?) {
        val (link, instance, node) = linkOf(entity)
        val targets = fields ?: link.overrides
        val violations = fields.orEmpty().withIndex().filter { it.value !in link.overrides }.map { Violation(listOf("fields", it.index.toString()), "TEMPLATE_FIELD_NOT_OVERRIDDEN", "${it.value} is not overridden") }
        if (violations.isNotEmpty()) throw ValidationFailedException(violations)
        ApplyContext.run {
            for (field in targets) {
                if ('.' !in field && node.metas.keys.none { planner.metaField(it.java) == field }) {
                    Props.set(entity, field, planner.resolve(instance, node.values.getValue(field)))
                    continue
                }
                val meta = node.metas.entries.first { field == planner.metaField(it.key.java) || field.startsWith(planner.metaField(it.key.java) + ".") }
                val holder = entity as ru.spliterash.core.data.entity.BaseEntity
                val existing = metas.find(meta.key.java as Class<ru.spliterash.core.meta.MetaEntity<*>>, holder)
                if ('.' !in field) {
                    if (existing == null) metas.attach(newMeta(meta.value, instance, holder))
                } else if (existing != null) {
                    val property = field.substringAfter('.')
                    Props.set(existing, property, planner.resolve(instance, meta.value.values.getValue(property)))
                    metas.update(existing)
                }
            }
            link.overrides = link.overrides - targets.toSet()
            entityManager.flush()
        }
    }

    internal fun newMeta(node: MetaNode, instance: TemplateInstance, holder: Any): ru.spliterash.core.meta.MetaEntity<*> {
        @Suppress("UNCHECKED_CAST")
        val meta = node.type.java.getDeclaredConstructor().newInstance() as ru.spliterash.core.meta.MetaEntity<ru.spliterash.core.data.entity.BaseEntity>
        meta.holder = holder as ru.spliterash.core.data.entity.BaseEntity
        for ((p, v) in node.values) Props.set(meta, p, planner.resolve(instance, v))
        return meta
    }

    /** The entity keeps its values and leaves the template for good: its key is excluded, so the plan does not make it again. */
    fun unlink(entity: Any) {
        val (link, instance, _) = linkOf(entity)
        instance.excludedKeys = (instance.excludedKeys + link.key!!).distinct().sorted()
        store.invalidate(instance.id)
        link.instance = null
        link.key = null
        link.overrides = emptyList()
        entityManager.flush()
    }

    /** Writes the value of an overridden field into the parameter or the setting it is bound to. */
    fun push(entity: Any, field: String) {
        val (link, instance, node) = linkOf(entity)
        if (field !in link.overrides) invalid(listOf("field"), "TEMPLATE_FIELD_NOT_OVERRIDDEN", "$field is not overridden")
        val metaEntry = node.metas.entries.firstOrNull { field.startsWith(planner.metaField(it.key.java) + ".") }
        val path = if (metaEntry != null) metaEntry.value.bindings[field.substringAfter('.')] else node.bindings[field]
        if (path == null) invalid(listOf("field"), "TEMPLATE_FIELD_NOT_REVERSIBLE", "$field is computed by the template, not read from a parameter or a setting")
        val value = if (metaEntry != null) {
            val meta = metas.find(metaEntry.key.java as Class<ru.spliterash.core.meta.MetaEntity<*>>, entity as ru.spliterash.core.data.entity.BaseEntity) ?: invalid(listOf("field"), "TEMPLATE_FIELD_NOT_OVERRIDDEN", "the meta is gone")
            store.json(Props.get(meta, field.substringAfter('.')))
        } else store.json(Props.get(entity, field))
        val info = store.registry[instance.template]
        val segments = path.split('.')
        val settings = segments.first() == "settings"
        val owner = if (settings) store.settingsRow(info) else instance
        support.check(Perms.of<Any>(if (settings) info.settingsName else info.instanceName, "update"), owner)
        val current = if (settings) (owner as TemplateSettings).settingsValue() else instance.paramsValue()
        val tree = store.mapper.valueToTree<ObjectNode>(current)
        var at = tree
        for (s in segments.drop(1).dropLast(1)) at = at.withObject(s)
        at.set(segments.last(), value)
        val changed = try {
            store.mapper.treeToValue(tree, if (settings) info.settingsClass else info.paramsClass)!!
        } catch (e: JacksonException) {
            invalid(listOf(field), "invalid", "the value does not fit ${segments.joinToString(".")}")
        }
        val rules = if (settings) info.definition.settingsViolations(changed) else info.definition.violations(changed, store.settings(info))
        if (rules.isNotEmpty()) throw ValidationFailedException(rules.map { it.copy(path = listOf(segments.first()) + it.path) })
        if (settings) {
            (owner as TemplateSettings).setSettingsValue(changed)
            staleness.settingsChanged(owner)
        } else {
            instance.setParamsValue(changed)
            staleness.paramsChanged(instance)
        }
        link.overrides = link.overrides - field
        store.invalidateAll()
        entityManager.flush()
    }
}
