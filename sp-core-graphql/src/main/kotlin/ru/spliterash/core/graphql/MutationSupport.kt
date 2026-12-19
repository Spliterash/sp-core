package ru.spliterash.core.graphql

import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import org.hibernate.Hibernate
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import org.springframework.security.access.AccessDeniedException
import ru.spliterash.core.annotations.BulkFailedException
import ru.spliterash.core.annotations.BulkItemFailure
import ru.spliterash.core.annotations.HasReferencesException
import ru.spliterash.core.annotations.NotFoundException
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.VersionConflictException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.graphql.api.BulkItemRef
import ru.spliterash.core.graphql.api.ReferenceUse
import ru.spliterash.core.graphql.api.Violations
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
) {
    /** The record, or `NotFound`. */
    fun <E : Any> load(type: Class<E>, typeName: String, id: UUID): E = entityManager.find(type, id) ?: throw NotFoundException(typeName, id)

    /** `VersionConflict` unless the record still has the version the client saw. */
    fun checkVersion(typeName: String, id: UUID, actual: Int, expected: Int) {
        if (actual != expected) throw VersionConflictException(typeName, id, actual)
    }

    /** `ValidationFailed` with every violation, or nothing when there are none. */
    fun requireValid(violations: Violations) {
        if (!violations.isEmpty) throw ValidationFailedException(violations.toList())
    }

    /** Refuses the operation (a plain GraphQL `FORBIDDEN`, never a member of a union) unless the policy allows it. */
    fun authorize(entity: String, operation: String, record: Any?) {
        if (!policy.allows(entity, operation, record)) throw AccessDeniedException("$entity.$operation is not allowed")
    }

    fun authorizeAction(action: String, record: Any?) {
        if (!policy.allowsAction(action, record)) throw AccessDeniedException("$action is not allowed")
    }

    fun persist(entity: Any) {
        entityManager.persist(entity)
        entityManager.flush()
    }

    fun flush() = entityManager.flush()

    /** Deletes the record; a foreign key that still points to it fails the flush and is translated after the rollback. */
    fun remove(entity: Any) {
        entityManager.remove(entity)
        entityManager.flush()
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
