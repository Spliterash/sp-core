package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.metamodel.Attribute
import jakarta.persistence.metamodel.SingularAttribute
import org.hibernate.engine.spi.SessionImplementor
import org.hibernate.persister.entity.AbstractEntityPersister
import ru.spliterash.core.annotations.BlockingReference
import ru.spliterash.core.annotations.HasReferencesException
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.read.ReadTransactions
import java.sql.SQLException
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

/** Raised by [ForeignKeyViolationResolver] when the blocking references have disappeared before they could be read: the operation is worth repeating. */
class ReferencesVanishedException(cause: Throwable) : RuntimeException("The blocking references are gone", cause)

/**
 * A delete that violates a foreign key (SQLState 23503) becomes [HasReferencesException] with the referencing records.
 * It runs after the rollback, in a new read-only transaction on the primary.
 */
class ForeignKeyViolationResolver(private val reads: ReadTransactions, private val finder: ReferenceFinder) : ConstraintViolationResolver {
    override fun resolve(error: Throwable): Throwable? {
        val violation = generateSequence(error) { it.cause?.takeIf { c -> c !== it } }.filterIsInstance<SQLException>()
            .firstOrNull { it.sqlState == FOREIGN_KEY_VIOLATION } ?: return null
        // The driver's message carries the server's "Detail:" line.
        val match = DELETE_DETAIL.find(violation.message ?: return null) ?: return null
        val id = runCatching { UUID.fromString(match.groupValues[1]) }.getOrNull() ?: return null
        return reads.forcePrimary {
            val type = finder.referencedType(match.groupValues[2], id) ?: return@forcePrimary null
            val references = finder.referencesTo(type, id)
            if (references.isEmpty()) ReferencesVanishedException(error) else HasReferencesException(type.simpleName, id, references)
        }
    }

    private companion object {
        const val FOREIGN_KEY_VIOLATION = "23503"
        val DELETE_DETAIL = Regex("""Key \(\w+\)=\(([^)]+)\) is still referenced from table "([^"]+)"""")
    }
}
