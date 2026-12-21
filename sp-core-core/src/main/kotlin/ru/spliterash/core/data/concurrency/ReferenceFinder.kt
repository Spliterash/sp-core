package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.metamodel.Attribute
import jakarta.persistence.metamodel.SingularAttribute
import org.hibernate.engine.spi.SessionImplementor
import org.hibernate.persister.entity.AbstractEntityPersister
import ru.spliterash.core.annotations.BlockingReference
import ru.spliterash.core.data.entity.BaseEntity
import java.util.UUID

/** Finds the records that point to a record through a to-one association. Built from the metamodel, queried with Criteria. */
class ReferenceFinder(private val entityManager: EntityManager) {
    /** At most [limit] referencing records per attribute. */
    fun referencesTo(target: Class<*>, id: UUID, limit: Int = REFERENCES_PER_ATTRIBUTE): List<BlockingReference> {
        val result = ArrayList<BlockingReference>()
        for (entity in entityManager.metamodel.entities) {
            for (attribute in entity.singularAttributes) {
                if (!attribute.isToOne() || !attribute.javaType.isAssignableFrom(target)) continue
                val builder = entityManager.criteriaBuilder
                val query = builder.createQuery(UUID::class.java)
                val root = query.from(entity.javaType)
                query.select(root.get<UUID>(BaseEntity::id.name))
                query.where(builder.equal(root.get<Any>(attribute.name).get<UUID>(BaseEntity::id.name), id))
                entityManager.createQuery(query).setMaxResults(limit).resultList
                    .mapTo(result) { BlockingReference(entity.javaType.simpleName, it, attribute.name) }
            }
        }
        return result
    }

    /** The entity type whose record [id] is pointed to from the table [referencingTable], found among the targets of its to-one attributes. */
    fun referencedType(referencingTable: String, id: UUID): Class<*>? {
        val session = entityManager.unwrap(SessionImplementor::class.java)
        for (entity in entityManager.metamodel.entities) {
            val persister = session.factory.mappingMetamodel.getEntityDescriptor(entity.javaType) as AbstractEntityPersister
            if (persister.tableName.replace("\"", "").substringAfterLast('.') != referencingTable) continue
            for (attribute in entity.singularAttributes.filter { it.isToOne() }) {
                if (entityManager.find(attribute.javaType, id) != null) return attribute.javaType
            }
        }
        return null
    }

    private fun SingularAttribute<*, *>.isToOne() =
        persistentAttributeType == Attribute.PersistentAttributeType.MANY_TO_ONE || persistentAttributeType == Attribute.PersistentAttributeType.ONE_TO_ONE

    companion object {
        const val REFERENCES_PER_ATTRIBUTE = 20
    }
}
