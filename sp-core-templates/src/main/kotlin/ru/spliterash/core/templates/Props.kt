package ru.spliterash.core.templates

import org.hibernate.Hibernate
import org.hibernate.proxy.HibernateProxy
import ru.spliterash.core.data.entity.BaseEntity
import java.util.UUID
import kotlin.reflect.KMutableProperty1
import kotlin.reflect.KProperty1
import kotlin.reflect.full.memberProperties
import kotlin.reflect.jvm.isAccessible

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
