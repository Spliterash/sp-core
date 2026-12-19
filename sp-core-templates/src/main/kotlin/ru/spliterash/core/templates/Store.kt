package ru.spliterash.core.templates

import jakarta.persistence.EntityManager
import org.hibernate.Hibernate
import org.hibernate.proxy.HibernateProxy
import org.springframework.core.ResolvableType
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.aop.support.AopUtils
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.spliterash.core.annotations.Template
import ru.spliterash.core.data.entity.BaseEntity
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.UUID
import kotlin.reflect.KClass
import kotlin.reflect.KMutableProperty1
import kotlin.reflect.KProperty1
import kotlin.reflect.full.memberProperties
import kotlin.reflect.jvm.isAccessible

/** What the runtime knows of one template. */
class TemplateInfo(
    val name: String,
    val revision: Int,
    val definition: TemplateDefinition<Any, Any>,
    val generates: List<KClass<*>>,
    val paramsClass: Class<*>,
    val settingsClass: Class<*>,
) {
    val instanceName get() = name + "TemplateInstance"
    val settingsName get() = name + "TemplateSettings"
}

/** The `@Template` components of the application. */
class TemplateRegistry(definitions: List<TemplateDefinition<*, *>>) {
    @Suppress("UNCHECKED_CAST")
    val templates: Map<String, TemplateInfo> = definitions.associate { bean ->
        val type = AopUtils.getTargetClass(bean)
        val annotation = AnnotatedElementUtils.findMergedAnnotation(type, Template::class.java) ?: error("${type.name} implements TemplateDefinition but is not marked @Template")
        val generic = ResolvableType.forClass(type).`as`(TemplateDefinition::class.java)
        annotation.name to TemplateInfo(
            annotation.name, annotation.revision, bean as TemplateDefinition<Any, Any>, annotation.generates.toList(),
            generic.getGeneric(0).resolve()!!, generic.getGeneric(1).resolve()!!,
        )
    }

    operator fun get(name: String): TemplateInfo = templates[name] ?: throw TemplateGraphException(name, "no such template; known: ${templates.keys.sorted()}")

    /** The templates that generate [type]. */
    fun generating(type: Class<*>): List<TemplateInfo> = templates.values.filter { t -> t.generates.any { it.java.isAssignableFrom(type) } }
}

/** Properties of entities by name: the runtime reads and writes what a template manages without generated code. */
internal object Props {
    private val cache = java.util.concurrent.ConcurrentHashMap<Pair<Class<*>, String>, KProperty1<Any, Any?>>()

    @Suppress("UNCHECKED_CAST")
    private fun property(type: Class<*>, name: String): KProperty1<Any, Any?> = cache.getOrPut(type to name) {
        (type.kotlin.memberProperties.firstOrNull { it.name == name } ?: error("${type.name} has no property $name")).also { it.isAccessible = true } as KProperty1<Any, Any?>
    }

    fun typeOf(entity: Any): Class<*> = Hibernate.getClass(entity)

    fun get(entity: Any, name: String): Any? = property(typeOf(entity), name).get(entity)

    fun set(entity: Any, name: String, value: Any?) {
        (property(typeOf(entity), name) as KMutableProperty1<Any, Any?>).set(entity, value)
    }

    /** The `TemplateLink` of a templated entity, or null when it is not linked (a null embedded value is the same as an empty one). */
    fun link(entity: Any): TemplateLink? = linkName(typeOf(entity))?.let { get(entity, it) as TemplateLink? }

    fun linkOrCreate(entity: Any): TemplateLink = link(entity) ?: TemplateLink().also { set(entity, linkName(typeOf(entity))!!, it) }

    fun linkName(type: Class<*>): String? = type.kotlin.memberProperties.firstOrNull { it.returnType.classifier == TemplateLink::class }?.name

    fun unproxy(value: Any?): Any? = Hibernate.unproxy(value)

    fun idOf(value: Any?): UUID? = when (value) {
        null -> null
        is HibernateProxy -> value.hibernateLazyInitializer.identifier as UUID
        is BaseEntity -> value.id
        else -> error("not an entity: $value")
    }
}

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
        val found = entityManager.createQuery(query.select(root).where(cb.equal(root.get<String>("templateColumn"), info.name))).resultList.firstOrNull()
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
        query.select(root).where(cb.equal(root.get<Any>(link).get<Any>("instance").get<UUID>("id"), instance.id))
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
