package ru.spliterash.core.graphql

import ru.spliterash.core.data.audit.HistoryRestore
import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import org.hibernate.Hibernate
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import ru.spliterash.core.annotations.BulkFailedException
import ru.spliterash.core.annotations.BulkItemFailure
import ru.spliterash.core.annotations.HasReferencesException
import ru.spliterash.core.annotations.NotFoundException
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.VersionConflictException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.events.EntityEvents
import ru.spliterash.core.graphql.api.BulkItemRef
import ru.spliterash.core.graphql.api.ReferenceUse
import ru.spliterash.core.graphql.api.Violations
import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.annotations.GlobalPermission
import ru.spliterash.core.annotations.Permission
import ru.spliterash.core.graphql.api.InputRef
import ru.spliterash.core.security.policy.Access
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.UUID

/**
 * The steps every generated mutation is made of. Each throws the standard error it names, which is how the build learns what
 * an operation can return: an operation that never calls `removeReferenced` cannot return `HasReferences`.
 */
class MutationSupport(
    val entityManager: EntityManager,
    private val policy: AccessPolicy,
    private val registry: () -> ApiRegistry,
    private val groups: ReferenceGroups,
    private val properties: ApiProperties,
    private val events: EntityEvents? = null,
    private val history: HistoryRestore? = null,
) {
    /** The record, or `NotFound`: a record the caller cannot read is as good as missing. */
    fun <E : Any> load(type: Class<E>, typeName: String, id: UUID): E = when (val access = policy.grant(Perms.read(typeName))) {
        Access.None -> throw NotFoundException(typeName, id)
        Access.Unconditional -> entityManager.find(type, id)
        is Access.Conditional -> {
            val cb = entityManager.criteriaBuilder
            val query = cb.createQuery(type)
            val root = query.from(type)
            query.select(root).where(*listOfNotNull(cb.equal(root.get<UUID>(BaseEntity::id.name), id), policy.predicate(Perms.read(typeName), root, cb, query)).toTypedArray())
            entityManager.createQuery(query).resultList.firstOrNull()
        }
    } ?: throw NotFoundException(typeName, id)

    /** The record as [load] gives it, or null when it does not exist at all. */
    fun <E : Any> loadIfExists(type: Class<E>, typeName: String, id: UUID): E? = if (entityManager.find(type, id) == null) null else load(type, typeName, id)

    /** Puts the properties [fields] of [entity] back to how they were in [revision]. */
    fun <E : BaseEntity> restore(type: Class<E>, entity: E, revision: Long, fields: Collection<String>?) = restorer().copy(type, entity.id, revision, entity, fields)

    /** A deleted record as it was in [revision], with its old id; it is not persisted yet. */
    fun <E : BaseEntity> recreate(type: Class<E>, id: UUID, revision: Long): E = restorer().recreate(type, id, revision)

    private fun restorer() = checkNotNull(history) { "Restoring a revision needs the audit of sp-core" }

    /** `VersionConflict` when [expected] is supplied and the record no longer has that version. */
    fun checkVersion(typeName: String, id: UUID, actual: Int, expected: Int?) {
        if (expected != null && actual != expected) throw VersionConflictException(typeName, id, actual)
    }

    /** `ValidationFailed` with every violation, or nothing when there are none. */
    fun requireValid(violations: Violations) {
        if (!violations.isEmpty) throw ValidationFailedException(violations.toList())
    }

    /** Refuses the operation unless some role gives [permission]: nothing is read for a caller that cannot succeed. */
    fun requireGrant(permission: Permission) = policy.requireGrant(permission)

    /** Refuses the operation (a plain GraphQL error, never a member of a union) unless the policy allows it on [entity]. */
    fun <E : Any> check(permission: EntityPermission<E>, entity: E) = policy.check(permission, entity)

    fun check(permission: GlobalPermission) = policy.check(permission)

    /**
     * `reference.notFound` for every id of an input the caller cannot read: it is the answer for an id that does not exist, so the
     * response does not tell whether a hidden record is there.
     */
    fun requireReadable(refs: List<InputRef>, violations: Violations) {
        for ((target, group) in refs.groupBy { it.target }) {
            val ids = group.map { it.id }.toSet()
            val descriptor = registry().entity(target)
            val visible = visibleIds(descriptor.entityClass, target, ids)
            group.filter { it.id !in visible }.forEach { violations.add(it.path, "reference.notFound", "the referenced record does not exist") }
        }
    }

    private fun visibleIds(type: Class<*>, typeName: String, ids: Set<UUID>): Set<UUID> {
        val cb = entityManager.criteriaBuilder
        val query = cb.createQuery(UUID::class.java)
        val root = query.from(type)
        query.select(root.get<UUID>(BaseEntity::id.name)).where(*listOfNotNull(root.get<UUID>(BaseEntity::id.name).`in`(ids), policy.predicate(Perms.read(typeName), root, cb, query)).toTypedArray())
        return entityManager.createQuery(query).resultList.toSet()
    }

    fun persist(entity: Any) {
        entityManager.persist(entity)
        entityManager.flush()
        events?.created(entity)
    }

    fun flush() = entityManager.flush()

    /** The state before an update, for [updated]. */
    fun <E : BaseEntity> snapshot(entity: E): E? = events?.snapshot(entity)

    /** Tells the listeners of the application about a flushed update; an input that changed nothing is not one. */
    fun <E : BaseEntity> updated(entity: E, previous: E?) {
        if (previous != null && entity.version != previous.version) events?.updated(entity, previous)
    }

    /** Deletes the record; a foreign key that still points to it fails the flush and is translated after the rollback. */
    fun remove(entity: Any) {
        removeMetas(entity)
        events?.deleted(entity)
        entityManager.remove(entity)
        entityManager.flush()
    }

    /** The metas of a holder go with it, through the ORM so that the audit records their deletion in the same revision. */
    private fun removeMetas(holder: Any) {
        val name = registry().descriptorOf(holder)?.name ?: return
        for (meta in registry().manifest.entities.filter { it.meta?.holder == name }) {
            @Suppress("UNCHECKED_CAST") val type = registry().entity(meta.name).entityClass as Class<Any>
            val cb = entityManager.criteriaBuilder
            val query = cb.createQuery(type)
            val root = query.from(type)
            query.select(root).where(cb.equal(root.get<Any>("holder"), holder))
            entityManager.createQuery(query).resultList.forEach(entityManager::remove)
        }
    }

    /**
     * Deletes a record that something may point to. It holds the record (`FOR UPDATE`), so that a write that references it
     * and this delete are serialised, and answers `HasReferences` for ids inside JSON, which no foreign key guards.
     */
    fun removeReferenced(typeName: String, entity: Any) {
        entityManager.lock(entity, LockModeType.PESSIMISTIC_WRITE)
        val id = (entity as BaseEntity).id
        val found = groups.find(typeName, id, jsonOnly = true)
        if (found.isNotEmpty()) throw HasReferencesException(typeName, id, emptyList(), groups.find(typeName, id))
        remove(entity)
    }

    /**
     * Checks the entity ids a JSON value of [entity] holds: every one must exist, and is locked `FOR SHARE` until the commit, so a
     * delete of the target waits. An id in an `acyclic` reference must not lead back to [entity].
     */
    fun checkReferences(owner: String, entity: Any, violations: Violations, uses: List<ReferenceUse>) {
        for ((target, byTarget) in uses.groupBy { it.target }) {
            val descriptor = registry().entity(target)
            val ids = byTarget.map { it.id }.toSet()
            val existing = groups.lockExisting(descriptor.entityClass, ids)
            byTarget.filter { it.id !in existing }.forEach { violations.add(it.path, "reference.notFound", "$target ${it.id} does not exist") }
        }
        if (violations.isEmpty) groups.findCycle(owner, entity as BaseEntity, uses.filter { it.acyclic && it.target == owner })?.let {
            violations.add(it.path, "reference.cycle", "the reference closes a cycle")
        }
    }

    /** `ValidationFailed` on the `items` path when a bulk operation is too big. */
    fun checkBulkSize(items: List<BulkItemRef>) {
        if (items.size > properties.bulk.maxItems) {
            throw ValidationFailedException(listOf(Violation(listOf("items"), "maxItems", "at most ${properties.bulk.maxItems} elements, got ${items.size}")))
        }
    }

    /** `BulkFailed` when any element failed: nothing is applied then. */
    fun requireNoFailures(failures: List<BulkItemFailure>) {
        if (failures.isNotEmpty()) throw BulkFailedException(failures)
    }
}
