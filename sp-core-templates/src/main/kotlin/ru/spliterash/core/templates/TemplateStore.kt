package ru.spliterash.core.templates

import jakarta.persistence.EntityManager
import org.hibernate.proxy.HibernateProxy
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.query.get
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

/** Data access of the templates: settings, instances, the desired graph of an instance (once per transaction). */
class TemplateStore(
    private val entityManager: EntityManager,
    val registry: TemplateRegistry,
    private val api: () -> ru.spliterash.core.graphql.ApiRegistry,
    val mapper: JsonMapper,
) {
    val apiRegistry get() = api()

    fun settingsRow(info: TemplateInfo): TemplateSettings {
        val cb = entityManager.criteriaBuilder
        val query = cb.createQuery(TemplateSettings::class.java)
        val root = query.from(TemplateSettings::class.java)
        val found = entityManager.createQuery(query.select(root).where(cb.equal(root.get(TemplateSettings::templateColumn), info.name))).resultList.firstOrNull()
        if (found != null) return found
        @Suppress("UNCHECKED_CAST")
        val row = (apiRegistry.entity(info.settingsName).entityClass as Class<TemplateSettings>).getDeclaredConstructor().newInstance()
        row.setSettingsValue(info.definition.defaultSettings())
        entityManager.persist(row)
        return row
    }

    fun settings(info: TemplateInfo): Any = settingsRow(info).settingsValue()

    /** The entities of [type] that [instance] generated, by key. */
    fun linked(instance: TemplateInstance, type: Class<*>): Map<String, Any> {
        val link = Props.linkName(type) ?: error("${type.name} is not @Templated")
        val cb = entityManager.criteriaBuilder
        @Suppress("UNCHECKED_CAST")
        val query = cb.createQuery(type as Class<Any>)
        val root = query.from(type)
        query.select(root).where(cb.equal(root.get<Any>(link).get<Any>("instance").get<UUID>(BaseEntity::id.name), instance.id))
        return entityManager.createQuery(query).resultList.associateBy { Props.link(it)!!.key!! }
    }

    private val cacheKey = Any()

    @Suppress("UNCHECKED_CAST")
    private fun cache(): MutableMap<UUID, Graph>? {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return null
        (TransactionSynchronizationManager.getResource(cacheKey) as? MutableMap<UUID, Graph>)?.let { return it }
        val map = HashMap<UUID, Graph>()
        TransactionSynchronizationManager.bindResource(cacheKey, map)
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCompletion(status: Int) {
                TransactionSynchronizationManager.unbindResourceIfPossible(cacheKey)
            }
        })
        return map
    }

    fun invalidate(instanceId: UUID) {
        cache()?.remove(instanceId)
    }

    fun invalidateAll() {
        cache()?.clear()
    }

    /** The desired graph of an instance; computed once per transaction, so ten edits of one instance read its parameters once. */
    fun graph(instance: TemplateInstance): Graph {
        val cache = cache()
        cache?.get(instance.id)?.let { return it }
        val info = registry[instance.template]
        val builder = GraphBuilder(instance.paramsValue(), settings(info))
        with(info.definition) { builder.desiredGraph(instance.paramsValue(), builder.settings) }
        return builder.build(info.name, info.generates.toSet()).also { cache?.put(instance.id, it) }
    }

    fun json(value: Any?): JsonNode = when (value) {
        null -> tools.jackson.databind.node.NullNode.getInstance()
        is HibernateProxy, is BaseEntity -> mapper.valueToTree(Props.idOf(value).toString())
        is Enum<*> -> mapper.valueToTree(value.name)
        else -> mapper.valueToTree(value)
    }
}
