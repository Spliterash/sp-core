package ru.spliterash.core.graphql

import jakarta.persistence.Tuple
import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Predicate
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import org.hibernate.query.criteria.JpaRoot
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.query.search
import ru.spliterash.core.data.query.searchRank
import ru.spliterash.core.data.read.ReadTransactions
import ru.spliterash.core.security.policy.Access
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.UUID

/**
 * The search over every \`@Searchable\` entity the caller may list, in one SQL statement: the entities are
 * a \`union all\`, ordered by the relevance of the best field. A closed field is searched only by those who may read it in every row.
 */
class GlobalSearch(
    private val entityManager: jakarta.persistence.EntityManager,
    private val registry: () -> ApiRegistry,
    private val manifest: Manifest,
    private val policy: AccessPolicy,
    private val reads: ReadTransactions,
    private val properties: ApiProperties,
) {
    fun search(text: String, types: List<String>?, first: Int): List<SearchHit> {
        if (first !in 1..properties.maxPageSize) throw BadRequestException("first must be between 1 and ${properties.maxPageSize}")
        val candidates = manifest.entities.filter { (types == null || it.name in types) && policy.grant(Perms.list(it.name)) != Access.None && policy.grant(Perms.read(it.name)) != Access.None }
            .map { entity -> entity to entity.searchable.filter { !registry().entity(entity.name).field(it).restricted || policy.isUnconditional(Perms.fieldRead(entity.name, it)) } }
            .filter { it.second.isNotEmpty() }
        if (candidates.isEmpty() || text.isBlank()) return emptyList()
        return reads.readOnly {
            val cb = entityManager.criteriaBuilder as HibernateCriteriaBuilder
            val parts = candidates.map { (entity, fields) ->
                val descriptor = registry().entity(entity.name)
                val q = cb.createTupleQuery()
                val root = q.from(descriptor.entityClass)
                val columns = fields.map { root.get<String>(it) }
                val score = columns.map<Expression<String>, Expression<Double>> { cb.searchRank(it, text) }.reduce { a, b -> cb.function("greatest", Double::class.javaObjectType, a, b) }
                q.multiselect(
                    cb.literal(entity.name).alias("hit_type"),
                    root.get<UUID>(BaseEntity::id.name).alias("hit_id"),
                    columns.first().alias("hit_title"),
                    score.alias("hit_score"),
                )
                val matches = cb.or(*columns.map<Expression<String>, Predicate> { cb.search(it, text) }.toTypedArray())
                // A row the caller may read only under a condition is found only when it satisfies the condition.
                q.where(policy.predicate(Perms.read(entity.name), root, cb, q)?.let { cb.and(matches, it) } ?: matches)
                q
            }
            val union = if (parts.size == 1) parts.single() else cb.unionAll(parts.first(), *parts.drop(1).toTypedArray())
            val outer = cb.createTupleQuery()
            val hits: JpaRoot<Tuple> = outer.from(outer.with(union))
            outer.multiselect(hits.get<String>("hit_type"), hits.get<UUID>("hit_id"), hits.get<String>("hit_title"), hits.get<Double>("hit_score"))
            outer.orderBy(cb.desc(hits.get<Double>("hit_score")), cb.asc(hits.get<UUID>("hit_id")))
            entityManager.createQuery(outer).setMaxResults(first).resultList.map {
                SearchHit(it.get(0, String::class.java), it.get(1, UUID::class.java), it.get(2, String::class.java) ?: "", it.get(3, Double::class.javaObjectType))
            }
        }
    }
}
