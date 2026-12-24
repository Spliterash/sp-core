package ru.spliterash.core.data.audit

import kotlin.reflect.jvm.kotlinProperty
import java.lang.reflect.Field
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
import ru.spliterash.core.data.config.SpCoreProperties
import ru.spliterash.core.data.entity.BaseEntity
import java.util.UUID

/** Reads from the history what restoring a record or undoing a change group takes; the mutations that do it check the rights and the rules. */
class HistoryRestore(
    private val entityManager: EntityManager,
    private val entityManagerFactory: EntityManagerFactory,
    private val properties: SpCoreProperties,
) {
    /**
     * The state of the record [id] as of [revision]; for the revision that deleted it, the last state before the deletion.
     * [ValidationFailedException] when the record did not exist then.
     */
    private fun <E : BaseEntity> stateAt(type: Class<E>, id: UUID, revision: Long): E {
        return find(type, id, revision) ?: find(type, id, revision - 1)
            ?: throw ValidationFailedException(listOf(Violation("revision", "the record did not exist in revision $revision")))
    }

    /** Envers takes no revision below 1, which here only means that there was nothing yet. */
    private fun <E : BaseEntity> find(type: Class<E>, id: UUID, revision: Long): E? =
        if (revision < 1) null else try {
            AuditReaderFactory.get(entityManager).find(type, id, revision)
        } catch (e: IllegalArgumentException) {
            // Hibernate's answer to stored JSON that the classes of today no longer describe.
            throw ValidationFailedException(listOf(Violation(listOf("revision"), "revision.unreadable", e.message ?: "the revision cannot be read")))
        }

    /**
     * What undoing the group [groupId] takes, in an order that keeps the references valid: records to create again, to change back, to
     * delete. [VersionConflictException] when any of them was changed after the group, [ValidationFailedException] when the state before the
     * group was never recorded (a record older than its history). Nothing is changed here.
     */
    fun steps(groupId: UUID): List<RollbackStep> {
        val revisions = revisionsOf(groupId)
        val plans = revisions.entityTypes.flatMap { name -> plansOf(name, revisions.numbers) }
        if (plans.size > properties.audit.rollbackMaxEntities) {
            throw ValidationFailedException(listOf(Violation("changeGroupId", "the group changed ${plans.size} records, at most ${properties.audit.rollbackMaxEntities} can be rolled back at once")))
        }
        // All checks first: either everything is undone or nothing is touched.
        for (plan in plans) {
            if (plan.firstKind != RevisionType.ADD && find(plan.type, plan.id, plan.firstRevision - 1) == null) {
                throw ValidationFailedException(listOf(Violation("changeGroupId", "the state of ${plan.type.simpleName} ${plan.id} before the group is not in its history")))
            }
            val current = entityManager.find(plan.type, plan.id)
            if (plan.lastKind == RevisionType.DEL) {
                if (current != null) throw VersionConflictException(plan.type.simpleName, plan.id, current.version)
            } else if (current != null && current.version != plan.lastVersion) {
                throw VersionConflictException(plan.type.simpleName, plan.id, current.version)
            }
        }
        // Children before the records they point to; the records to create again go the other way round.
        val order = deletionOrder(plans.map { it.type }.distinct())
        fun of(kind: RevisionKind) = plans.filter { it.undoes == kind }.sortedBy { order.indexOf(it.type) }.map { RollbackStep(it.type, it.id, kind, it.firstRevision - 1) }
        return of(RevisionKind.DELETED).reversed() + of(RevisionKind.UPDATED) + of(RevisionKind.CREATED)
    }

    private class Revisions(val numbers: List<Long>, val entityTypes: Set<String>)

    private class Plan(val type: Class<BaseEntity>, val id: UUID, val firstRevision: Long, val firstKind: RevisionType, val lastKind: RevisionType, val lastVersion: Int) {
        /** What the group did to the record as a whole; null for one it created and deleted. */
        val undoes = when {
            firstKind == RevisionType.ADD -> if (lastKind == RevisionType.DEL) null else RevisionKind.CREATED
            lastKind == RevisionType.DEL -> RevisionKind.DELETED
            else -> RevisionKind.UPDATED
        }
    }

    private fun revisionsOf(groupId: UUID): Revisions {
        val builder = entityManager.criteriaBuilder
        val query = builder.createQuery(SpCoreRevision::class.java)
        val root = query.from(SpCoreRevision::class.java)
        query.select(root).where(builder.equal(root.get<UUID>(SpCoreRevision::changeGroupId.name), groupId))
        val found = entityManager.createQuery(query).resultList
        if (found.isEmpty()) throw ValidationFailedException(listOf(Violation("changeGroupId", "there is no change group $groupId")))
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

    /** A new record [id] in the audited state of [revision], not persisted yet. */
    @Suppress("UNCHECKED_CAST")
    fun <E : BaseEntity> recreate(type: Class<E>, id: UUID, revision: Long): E {
        val session = entityManager.unwrap(SessionImplementor::class.java)
        return (session.factory.mappingMetamodel.getEntityDescriptor(type).instantiate(id, session) as E).also { copy(type, id, revision, it) }
    }

    /**
     * Copies the audited state of the record [id] in [revision] to [target]: all of it, or the properties [only]. A reference to a record
     * that is gone and a required property without a value are violations.
     */
    fun <E : BaseEntity> copy(type: Class<E>, id: UUID, revision: Long, target: E, only: Collection<String>? = null) {
        val snapshot = stateAt(type, id, revision)
        val empty = emptyPrimitives(type, id, revision)
        val session = entityManager.unwrap(SessionImplementor::class.java)
        val persister = session.factory.mappingMetamodel.getEntityDescriptor(type)
        val violations = ArrayList<Violation>()
        for (name in persister.propertyNames) {
            if (name in SYSTEM_FIELDS || notAudited(type, name) || (only != null && name !in only)) continue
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
            if (name in empty || (value == null && required(type, name))) {
                violations += Violation(listOf(name), "required", "the field is empty in the revision and required now")
                continue
            }
            persister.setValue(target, index, value)
        }
        if (violations.isNotEmpty()) throw ValidationFailedException(violations)
    }

    /** Envers leaves a primitive property without a stored value at 0 or false, so the snapshot alone does not show that there was none. */
    private fun emptyPrimitives(type: Class<out BaseEntity>, id: UUID, revision: Long): Set<String> {
        val names = entityManager.metamodel.entity(type).singularAttributes.map { it.name }
            .filter { it !in SYSTEM_FIELDS && !notAudited(type, it) && field(type, it)?.type?.isPrimitive == true }
        if (names.isEmpty()) return emptySet()
        fun row(at: Long): List<Any?>? {
            if (at < 1) return null
            val query = AuditReaderFactory.get(entityManager).createQuery().forEntitiesAtRevision(type, at).add(AuditEntity.id().eq(id))
            names.forEach { query.addProjection(AuditEntity.property(it)) }
            val rows = query.resultList
            return if (rows.isEmpty()) null else (rows.first() as? Array<*>)?.toList() ?: listOf(rows.first())
        }
        val values = row(revision) ?: row(revision - 1) ?: return emptySet()
        return names.filterIndexed { i, _ -> values[i] == null }.toSet()
    }

    private fun field(type: Class<*>, name: String): Field? =
        generateSequence<Class<*>>(type) { it.superclass }.firstNotNullOfOrNull { c -> c.declaredFields.firstOrNull { it.name == name } }

    private fun notAudited(type: Class<*>, name: String): Boolean = field(type, name)?.isAnnotationPresent(NotAudited::class.java) == true

    private fun required(type: Class<*>, name: String): Boolean = field(type, name)?.kotlinProperty?.returnType?.isMarkedNullable == false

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
