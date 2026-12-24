package ru.spliterash.core.graphql

import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import ru.spliterash.core.annotations.ReferenceGroup
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.api.ReferenceUse
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.UUID

/**
 * Who refers to a record: foreign keys and ids inside JSON columns, from the reference catalog the build wrote into the manifest.
 * Also the locks and the cycle search of the JSON references that are checked when an owner is written.
 */
class ReferenceGroups(
    private val entityManager: EntityManager,
    private val registry: () -> ApiRegistry,
    private val policy: AccessPolicy,
) {
    private val builder get() = entityManager.criteriaBuilder as HibernateCriteriaBuilder

    /** One group per (type, field) that has at least one reference to [id]; [jsonOnly] skips foreign keys. The count is of all of them, the ids are the page from [offset]. */
    fun find(typeName: String, id: UUID, jsonOnly: Boolean = false, offset: Int = 0, limit: Int = ID_LIMIT): List<ReferenceGroup> =
        registry().manifest.references.filter { it.target == typeName && (!jsonOnly || it.kind == "JSON") }.mapNotNull { ref ->
            val type = ownerClass(ref.owner) ?: return@mapNotNull null
            val unconditional = policy.isUnconditional(Perms.read(ref.owner))
            val count = count(type, ref, id)
            if (count == 0L) null else ReferenceGroup(ref.owner, ref.field, count.toInt(), if (unconditional) ids(type, ref, id, offset, limit) else null)
        }

    private fun ownerClass(name: String): Class<*>? =
        registry().entities[name]?.entityClass ?: entityManager.metamodel.entities.firstOrNull { it.name == name }?.javaType

    private fun count(type: Class<*>, ref: ManifestReference, id: UUID): Long {
        val cb = builder
        val q = cb.createQuery(Long::class.javaObjectType)
        val root = q.from(type)
        q.select(cb.count(root)).where(match(cb, root, ref, id))
        return entityManager.createQuery(q).singleResult
    }

    private fun ids(type: Class<*>, ref: ManifestReference, id: UUID, offset: Int, limit: Int): List<UUID> {
        val cb = builder
        val q = cb.createQuery(UUID::class.java)
        val root = q.from(type)
        q.select(root.get<UUID>(BaseEntity::id.name)).where(match(cb, root, ref, id)).orderBy(cb.asc(root.get<UUID>(BaseEntity::id.name)))
        return entityManager.createQuery(q).setFirstResult(offset).setMaxResults(limit).resultList
    }

    private fun match(cb: HibernateCriteriaBuilder, root: jakarta.persistence.criteria.Root<*>, ref: ManifestReference, id: UUID) = when (ref.kind) {
        "FK" -> cb.equal(root.get<Any>(ref.field).get<UUID>(BaseEntity::id.name), id)
        else -> cb.isTrue(cb.jsonExists(root.get<Any>(ref.field), ref.jsonPath + " ? (@ == \$id)").passing("id", cb.literal(id.toString())))
    }

    /** Ids among [ids] that exist, each row locked `FOR SHARE` until the end of the transaction. */
    fun lockExisting(type: Class<*>, ids: Set<UUID>): Set<UUID> {
        val cb = builder
        val q = cb.createQuery(UUID::class.java)
        val root = q.from(type)
        q.select(root.get<UUID>(BaseEntity::id.name)).where(root.get<UUID>(BaseEntity::id.name).`in`(ids)).orderBy(cb.asc(root.get<UUID>(BaseEntity::id.name)))
        return entityManager.createQuery(q).setLockMode(LockModeType.PESSIMISTIC_READ).resultList.toSet()
    }

    /**
     * Whether following the acyclic references from [entity] leads back to it. Returns the reference of [entity] that starts the
     * cycle. Levels are read in batches; the search stops after [MAX_NODES] records.
     */
    @Suppress("UNCHECKED_CAST")
    fun findCycle(owner: String, entity: BaseEntity, uses: List<ReferenceUse>): ReferenceUse? {
        val self = entity.idOrNull ?: return null
        val descriptor = registry().entity(owner) as ApiDescriptor<Any>
        for (start in uses) {
            val seen = HashSet<UUID>()
            var frontier = setOf(start.id)
            while (frontier.isNotEmpty() && seen.size < MAX_NODES) {
                if (self in frontier) return start
                seen += frontier
                val q = builder.createQuery(descriptor.entityClass)
                val root = q.from(descriptor.entityClass)
                q.select(root).where(root.get<UUID>(BaseEntity::id.name).`in`(frontier))
                val next = entityManager.createQuery(q).resultList.flatMap { descriptor.references(it) }
                    .filter { it.acyclic && it.target == owner }.map { it.id }.toSet()
                frontier = next - seen
            }
        }
        return null
    }

    private companion object {
        const val ID_LIMIT = 20
        const val MAX_NODES = 10_000
    }
}
