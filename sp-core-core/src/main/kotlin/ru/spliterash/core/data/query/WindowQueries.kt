package ru.spliterash.core.data.query

import jakarta.persistence.EntityManager
import jakarta.persistence.Tuple
import jakarta.persistence.criteria.Expression
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import org.hibernate.query.criteria.JpaCriteriaQuery
import org.hibernate.query.criteria.JpaRoot
import ru.spliterash.core.data.entity.BaseEntity
import java.util.UUID

/**
 * Queries for "children of many parents" that would otherwise need N+1 selects or raw SQL.
 *
 * [firstPerParent] numbers the children inside each parent with a window function and keeps the first ones: one
 * statement for the whole batch of parents. It is built from Criteria only, as a derived table (`FROM (SELECT ...)`) or as a
 * CTE (`WITH ... AS`), which return the same rows.
 */
class WindowQueries(private val entityManager: EntityManager) {
    /** The way the numbered rows are fed into the outer query. */
    enum class Source { DERIVED_TABLE, CTE }

    /**
     * At most [limit] children of every parent in [parentIds], ordered by [orderBy] (`descending` reverses it).
     * [parentAttribute] is the to-one attribute of the child that points to the parent. Every parent id is a key of the result;
     * a parent without children has an empty list.
     */
    fun <C : BaseEntity> firstPerParent(
        child: Class<C>,
        parentAttribute: String,
        parentIds: Collection<UUID>,
        orderBy: String,
        limit: Int,
        descending: Boolean = false,
        source: Source = Source.DERIVED_TABLE,
    ): Map<UUID, List<C>> {
        val empty = parentIds.associateWith { emptyList<C>() }
        if (parentIds.isEmpty()) return empty
        val builder = entityManager.criteriaBuilder as HibernateCriteriaBuilder
        val outer = builder.createTupleQuery()
        val numbered = numberedRows(builder, child, parentAttribute, parentIds, orderBy, descending, outer, source)

        val entity = outer.from(child)
        val parentId = entity.get<Any>(parentAttribute).get<UUID>(BaseEntity::id.name)
        outer.multiselect(entity, parentId)
        outer.where(builder.equal(entity.get<UUID>(BaseEntity::id.name), numbered.id), builder.le(numbered.number, limit.toLong()))
        outer.orderBy(builder.asc(numbered.parent), builder.asc(numbered.number))

        val rows = entityManager.createQuery(outer).resultList
        @Suppress("UNCHECKED_CAST")
        return empty + rows.groupBy({ it.get(1, UUID::class.java) }, { it.get(0) as C })
    }

    /** The number of children of every parent in [parentIds] with one grouped statement; a parent without children has 0. */
    fun <C : BaseEntity> countPerParent(child: Class<C>, parentAttribute: String, parentIds: Collection<UUID>): Map<UUID, Long> {
        val zeros = parentIds.associateWith { 0L }
        if (parentIds.isEmpty()) return zeros
        val builder = entityManager.criteriaBuilder
        val query = builder.createTupleQuery()
        val root = query.from(child)
        val parentId = root.get<Any>(parentAttribute).get<UUID>(BaseEntity::id.name)
        query.multiselect(parentId, builder.count(root)).where(parentId.`in`(parentIds)).groupBy(parentId)
        return zeros + entityManager.createQuery(query).resultList.associate { it.get(0, UUID::class.java) to it.get(1, java.lang.Long::class.java).toLong() }
    }

    private class Numbered(val id: Expression<UUID>, val parent: Expression<UUID>, val number: Expression<Long>)

    /** Adds the numbering query to [outer] as a derived table or CTE and returns its columns as expressions of the outer query. */
    private fun <C : BaseEntity> numberedRows(
        builder: HibernateCriteriaBuilder,
        child: Class<C>,
        parentAttribute: String,
        parentIds: Collection<UUID>,
        orderBy: String,
        descending: Boolean,
        outer: JpaCriteriaQuery<Tuple>,
        source: Source,
    ): Numbered {
        fun fill(root: JpaRoot<C>, select: (Expression<UUID>, Expression<UUID>, Expression<Long>) -> Unit, where: (jakarta.persistence.criteria.Predicate) -> Unit) {
            val parentId = root.get<Any>(parentAttribute).get<UUID>(BaseEntity::id.name)
            val order = if (descending) builder.desc(root.get<Any>(orderBy)) else builder.asc(root.get<Any>(orderBy))
            val window = builder.createWindow().partitionBy(parentId).orderBy(order, builder.asc(root.get<UUID>(BaseEntity::id.name)))
            select(root.get<UUID>(BaseEntity::id.name), parentId, builder.rowNumber(window))
            where(parentId.`in`(parentIds))
        }
        val derived: JpaRoot<Tuple> = when (source) {
            Source.DERIVED_TABLE -> {
                val sub = outer.subquery(Tuple::class.java)
                val root = sub.from(child)
                fill(root, { id, parent, number -> sub.multiselect(id.alias(ID), parent.alias(PARENT), number.alias(NUMBER)) }, { sub.where(it) })
                outer.from(sub)
            }
            Source.CTE -> {
                val inner = builder.createTupleQuery()
                val root = inner.from(child)
                fill(root, { id, parent, number -> inner.multiselect(id.alias(ID), parent.alias(PARENT), number.alias(NUMBER)) }, { inner.where(it) })
                outer.from(outer.with(inner))
            }
        }
        return Numbered(derived.get(ID), derived.get(PARENT), derived.get(NUMBER))
    }

    private companion object {
        const val ID = "row_id"
        const val PARENT = "parent_id"
        const val NUMBER = "row_number"
    }
}
