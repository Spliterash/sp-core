package ru.spliterash.core.data.audit

import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.metamodel.Attribute
import org.hibernate.Hibernate
import org.hibernate.engine.spi.SessionImplementor
import org.hibernate.envers.AuditReaderFactory
import org.hibernate.envers.NotAudited
import org.hibernate.envers.RevisionType
import org.hibernate.envers.query.AuditEntity
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.VersionConflictException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.data.concurrency.expectVersion
import ru.spliterash.core.data.config.SpCoreProperties
import ru.spliterash.core.data.entity.BaseEntity
import java.util.UUID

/**
 * Restores a record to an earlier revision, or undoes a whole change group. Both run as an ordinary change in a
 * [MutationTransaction] (a new revision, `version + 1`), never silently over somebody else's work.
 */
class HistoryRestore(
    private val mutations: MutationTransaction,
    private val entityManager: EntityManager,
    private val entityManagerFactory: EntityManagerFactory,
    private val properties: SpCoreProperties,
) {
    /**
     * Puts the audited fields of the record [id] back to how they were in [revision]. When [expectedVersion] is supplied and
     * the record still exists, its version must match; omitting [expectedVersion] skips the check, and when the record was
     * deleted it is created again with the same id.
     * Throws [VersionConflictException] on a stale version and [ValidationFailedException] when the revision refers to a record that is gone.
     */
    fun <E : BaseEntity> restoreVersion(type: Class<E>, id: UUID, revision: Long, expectedVersion: Int? = null): E = mutations.run {
        val snapshot = AuditReaderFactory.get(entityManager).find(type, id, revision)
            ?: throw ValidationFailedException(listOf(Violation("revision", "the record did not exist in revision $revision")))
        val current = entityManager.find(type, id)
        if (current != null && expectedVersion != null) {
            current.expectVersion(expectedVersion)
        }
        apply(type, id, snapshot, current)
    }

    /**
     * Undoes every change of the group [groupId] in one transaction and a new group: changed records go back to their state before
     * the group, created ones are deleted, deleted ones are created again. If any record was changed after the group, the answer is
     * [VersionConflictException]; if a created record is now referenced, `HasReferencesException`; if the state before the group was
     * never recorded (a record older than its history), [ValidationFailedException]. Nothing is changed then.
     */
    fun rollbackGroup(groupId: UUID) = mutations.run {
        val reader = AuditReaderFactory.get(entityManager)
        val revisions = revisionsOf(groupId)
        val plans = revisions.entityTypes.flatMap { name -> plansOf(name, revisions.numbers) }
        if (plans.size > properties.audit.rollbackMaxEntities) {
            throw ValidationFailedException(listOf(Violation("groupId", "the group changed ${plans.size} records, at most ${properties.audit.rollbackMaxEntities} can be rolled back at once")))
        }
        // All checks first: either everything is undone or nothing is touched.
        for (plan in plans) {
            if (plan.firstKind != RevisionType.ADD && reader.find(plan.type, plan.id, plan.firstRevision - 1) == null) {
                throw ValidationFailedException(listOf(Violation("groupId", "the state of ${plan.type.simpleName} ${plan.id} before the group is not in its history")))
            }
            val current = entityManager.find(plan.type, plan.id)
            if (plan.lastKind == RevisionType.DEL) {
                if (current != null) throw VersionConflictException(plan.type.simpleName, plan.id, current.version)
            } else if (current != null && current.version != plan.lastVersion) {
                throw VersionConflictException(plan.type.simpleName, plan.id, current.version)
            }
        }
        val deletions = ArrayList<BaseEntity>()
        for (plan in plans) {
            val current = entityManager.find(plan.type, plan.id)
            val before = reader.find(plan.type, plan.id, plan.firstRevision - 1)
            if (before == null) {
                if (current != null) deletions += current
            } else {
                apply(plan.type, plan.id, before, current)
            }
        }
        entityManager.flush()
        // Children before the records they point to, flushed type by type.
        for (type in deletionOrder(deletions.map { Hibernate.getClass(it) }.distinct())) {
            deletions.filter { Hibernate.getClass(it) == type }.forEach(entityManager::remove)
            entityManager.flush()
        }
    }

    private class Revisions(val numbers: List<Long>, val entityTypes: Set<String>)

    private class Plan(val type: Class<BaseEntity>, val id: UUID, val firstRevision: Long, val firstKind: RevisionType, val lastKind: RevisionType, val lastVersion: Int)

    private fun revisionsOf(groupId: UUID): Revisions {
        val builder = entityManager.criteriaBuilder
        val query = builder.createQuery(SpCoreRevision::class.java)
        val root = query.from(SpCoreRevision::class.java)
        query.select(root).where(builder.equal(root.get<UUID>(SpCoreRevision::changeGroupId.name), groupId))
        val found = entityManager.createQuery(query).resultList
        if (found.isEmpty()) throw ValidationFailedException(listOf(Violation("groupId", "there is no change group $groupId")))
        return Revisions(found.map { it.rev }, found.flatMap { it.entityTypes.toList() }.toSet())
    }

    @Suppress("UNCHECKED_CAST")
    private fun plansOf(entityName: String, revisions: List<Long>): List<Plan> {
        val type = entityManagerFactory.metamodel.entities.firstOrNull { it.name == entityName }?.javaType as? Class<BaseEntity> ?: return emptyList()
        val rows = AuditReaderFactory.get(entityManager).createQuery().forRevisionsOfEntity(type, false, true)
            .add(AuditEntity.revisionNumber().`in`(revisions.toTypedArray()))
            .addOrder(AuditEntity.revisionNumber().asc())
            .resultList.map { it as Array<*> }
        return rows.groupBy { (it[0] as BaseEntity).id }.map { (id, steps) ->
            val last = steps.last()
            Plan(type, id, (steps.first()[1] as SpCoreRevision).rev, steps.first()[2] as RevisionType, last[2] as RevisionType, (last[0] as BaseEntity).version)
        }
    }

    /** Copies the audited state of [snapshot] to the record [id] (existing [current], or a new one with the same id). */
    private fun <E : BaseEntity> apply(type: Class<E>, id: UUID, snapshot: E, current: E?): E {
        val session = entityManager.unwrap(SessionImplementor::class.java)
        val persister = session.factory.mappingMetamodel.getEntityDescriptor(type)
        val target = current ?: @Suppress("UNCHECKED_CAST") (persister.instantiate(id, session) as E)
        val violations = ArrayList<Violation>()
        for (name in persister.propertyNames) {
            if (name in SYSTEM_FIELDS || notAudited(type, name)) continue
            val index = persister.getPropertyIndex(name)
            var value = persister.getValue(snapshot, index)
            val attribute = entityManager.metamodel.entity(type).getAttribute(name)
            if (value != null && attribute.persistentAttributeType in TO_ONE) {
                val targetType = Hibernate.getClassLazy(value)
                val targetId = entityManagerFactory.persistenceUnitUtil.getIdentifier(value)
                if (entityManager.find(targetType, targetId) == null) {
                    violations += Violation(name, "refers to a record that no longer exists")
                    continue
                }
                value = entityManager.getReference(targetType, targetId)
            }
            persister.setValue(target, index, value)
        }
        if (violations.isNotEmpty()) throw ValidationFailedException(violations)
        if (current == null) entityManager.persist(target)
        return target
    }

    private fun notAudited(type: Class<*>, name: String): Boolean =
        generateSequence<Class<*>>(type) { it.superclass }.firstNotNullOfOrNull { c -> c.declaredFields.firstOrNull { it.name == name } }
            ?.isAnnotationPresent(NotAudited::class.java) == true

    /** Types so that a type comes before the types it points to. */
    private fun deletionOrder(types: List<Class<*>>): List<Class<*>> {
        val pointsTo = types.associateWith { type ->
            entityManager.metamodel.entity(type).singularAttributes
                .filter { it.persistentAttributeType in TO_ONE && it.javaType in types && it.javaType != type }.map { it.javaType }
        }
        val ordered = ArrayList<Class<*>>()
        val visiting = HashSet<Class<*>>()
        fun visit(type: Class<*>) {
            if (type in ordered || !visiting.add(type)) return
            // Whoever points to this type must be deleted first.
            types.filter { type in pointsTo.getValue(it) }.forEach(::visit)
            ordered += type
        }
        types.forEach(::visit)
        return ordered
    }

    private companion object {
        val SYSTEM_FIELDS = setOf(BaseEntity::id.name, BaseEntity::version.name, BaseEntity::createdAt.name, BaseEntity::updatedAt.name)
        val TO_ONE = setOf(Attribute.PersistentAttributeType.MANY_TO_ONE, Attribute.PersistentAttributeType.ONE_TO_ONE)
    }
}
