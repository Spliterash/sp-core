package ru.spliterash.core.data.events

import jakarta.persistence.EntityManager
import org.hibernate.Hibernate
import org.hibernate.engine.spi.SessionImplementor
import org.hibernate.persister.entity.EntityPersister
import org.hibernate.proxy.HibernateProxy
import org.hibernate.type.BasicType
import org.hibernate.type.CollectionType
import org.hibernate.type.EntityType
import org.hibernate.type.Type
import ru.spliterash.core.data.entity.BaseEntity
import tools.jackson.databind.JavaType
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.util.UUID

/**
 * The state of a deleted entity as JSON and back: a reference is the id of its target, a JSON column keeps its declared type.
 * Nothing is loaded to take a snapshot; the references of a restored entity are lazy proxies of the current session.
 */
class EntitySnapshots(private val entityManager: EntityManager, private val mapper: JsonMapper) {
    fun capture(persister: EntityPersister, state: Array<out Any?>): ObjectNode {
        val out = mapper.createObjectNode()
        persister.propertyNames.forEachIndexed { i, name ->
            val type = persister.propertyTypes[i]
            when (val value = state[i]) {
                null -> out.putNull(name)
                else -> when (type) {
                    is CollectionType -> Unit
                    is EntityType -> out.put(name, idOf(value).toString())
                    else -> out.set(name, mapper.readTree(mapper.writerFor(jsonType(type)).writeValueAsBytes(value)))
                }
            }
        }
        return out
    }

    /** A detached instance of [type]; needs an open session, where its references can still be loaded. */
    @Suppress("UNCHECKED_CAST")
    fun <E : Any> restore(type: Class<E>, id: UUID, data: JsonNode): E {
        val session = entityManager.unwrap(SessionImplementor::class.java)
        val persister = session.factory.mappingMetamodel.getEntityDescriptor(type)
        val instance = persister.instantiate(id, session)
        val values = persister.getValues(instance)
        persister.propertyNames.forEachIndexed { i, name ->
            val node = data.get(name) ?: return@forEachIndexed
            val property = persister.propertyTypes[i]
            values[i] = when {
                node.isNull -> if (property.returnedClass.isPrimitive) values[i] else null
                property is EntityType -> entityManager.getReference(property.returnedClass, UUID.fromString(node.asString()))
                else -> mapper.readerFor(jsonType(property)).readValue(mapper.writeValueAsBytes(node))
            }
        }
        persister.setValues(instance, values)
        return Hibernate.unproxy(instance) as E
    }

    // Hibernate keeps the declared generic type of a JSON column; without it a List of a sealed hierarchy comes back as maps.
    private fun jsonType(type: Type): JavaType =
        mapper.constructType(if (type is BasicType<*>) type.javaTypeDescriptor.javaType else type.returnedClass)

    private fun idOf(entity: Any): UUID =
        if (entity is HibernateProxy) entity.hibernateLazyInitializer.identifier as UUID else (entity as BaseEntity).id
}
