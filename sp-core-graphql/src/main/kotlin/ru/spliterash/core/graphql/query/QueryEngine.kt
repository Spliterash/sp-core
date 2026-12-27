package ru.spliterash.core.graphql.query

import ru.spliterash.core.security.policy.paths
import ru.spliterash.core.security.policy.RowFacts
import ru.spliterash.core.security.policy.PermissionDeniedException
import ru.spliterash.core.graphql.api.ProxyIds
import ru.spliterash.core.annotations.EntityPermission
import jakarta.persistence.EntityManager
import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.JoinType
import jakarta.persistence.criteria.Order
import jakarta.persistence.criteria.Predicate
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import org.hibernate.query.criteria.JpaRoot
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.query.searchRank
import ru.spliterash.core.data.read.ReadTransactions
import ru.spliterash.core.graphql.ApiProperties
import ru.spliterash.core.graphql.ApiRegistry
import ru.spliterash.core.graphql.BadRequestException
import ru.spliterash.core.graphql.InvalidCursorException
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.api.ApiField
import ru.spliterash.core.graphql.api.ApiKind
import ru.spliterash.core.graphql.Perms
import ru.spliterash.core.security.policy.Access
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.UUID

/**
 * Reads entities for the API: filters, sorting, keyset and offset pagination, and the batched windows of relations.
 * Everything is built with Criteria; to-one references that are filtered, sorted or selected are fetched with one left join each.
 */
class QueryEngine(
    private val entityManager: EntityManager,
    private val registry: () -> ApiRegistry,
    private val properties: ApiProperties,
    private val reads: ReadTransactions,
    private val policy: AccessPolicy,
    extraOperations: List<FilterOperation> = emptyList(),
) {
    private val operations = (BuiltinFilters.all + ListHas + extraOperations).associateBy { it.name }
    private val builder get() = entityManager.criteriaBuilder as HibernateCriteriaBuilder

    // ---- sorting

    internal fun keys(d: ApiDescriptor<*>, orderBy: List<Map<String, Any?>>): List<OrderKey> {
        val keys = orderBy.map { item ->
            if (item.size != 1) throw BadRequestException("An orderBy element must name exactly one field")
            chain(d, item.entries.single().key, item.entries.single().value, emptyList())
        }.toMutableList()
        if (keys.none { it.chain == listOf("id") }) keys += OrderKey(listOf("id"), false)
        return keys
    }

    @Suppress("UNCHECKED_CAST")
    private fun chain(d: ApiDescriptor<*>, name: String, value: Any?, prefix: List<String>): OrderKey {
        val field = d.fields.firstOrNull { it.name == name } ?: throw BadRequestException("Unknown sort field $name")
        return if (field.kind == ApiKind.ENTITY) {
            val inner = (value as? Map<String, Any?>)?.entries?.singleOrNull() ?: throw BadRequestException("Sorting by $name needs one field of the referenced type")
            chain(registry().entity(field.typeName), inner.key, inner.value, prefix + name)
        } else {
            requireReachable(d, field, prefix.isNotEmpty())
            OrderKey(prefix + name, value.toString() == "DESC")
        }
    }

    /**
     * A filter, a sort or a cursor on a value tells something about it, so it needs the right to read it without a condition:
     * the target of a reference we went through (`crossed`), and a closed field. The id of a reference is the foreign key and is always open.
     */
    private fun requireReachable(d: ApiDescriptor<*>, field: ApiField<*>, crossed: Boolean) {
        if (field.name == "id") return
        if (crossed && !policy.isUnconditional(Perms.read(d.name))) throw policy.denied(Perms.read(d.name))
        if (field.restricted && !policy.isUnconditional(Perms.fieldRead(d.name, field.name))) throw policy.denied(Perms.fieldRead(d.name, field.name))
    }

    // ---- rights on lists

    /** Refuses a list of [d] unless [permission] follows from its [filter]: what is hidden from the caller is never left out silently. */
    fun requireComplete(permission: EntityPermission<*>, d: ApiDescriptor<*>, filter: Map<String, Any?>?) {
        if (policy.isUnconditional(permission)) return
        policy.requireGrant(permission)
        if (!policy.covers(permission, RowFacts(facts(d, filter)))) throw incomplete(permission)
    }

    /** The parents among [parentIds] whose children selected by [filter] are all open to the caller; [parentField] is the reference of the child. */
    fun completeFor(permission: EntityPermission<*>, d: ApiDescriptor<*>, filter: Map<String, Any?>?, parentField: String, parentIds: Collection<UUID>): Set<UUID> {
        if (policy.isUnconditional(permission)) return parentIds.toSet()
        policy.requireGrant(permission)
        val facts = facts(d, filter)
        val known = parentIds.filter { policy.covers(permission, RowFacts(facts + (listOf(parentField, "id") to setOf<Any?>(it)))) }.toSet()
        val rest = parentIds - known
        if (rest.isEmpty()) return known
        return known + reads.readOnly {
            val cb = builder
            val query = cb.createQuery(registry().entity(d.field(parentField).typeName).entityClass)
            val root = query.from(query.resultType)
            query.where(root.get<UUID>(BaseEntity::id.name).`in`(rest))
            entityManager.createQuery(query).resultList.filter { policy.covers(permission, RowFacts(facts, parentField, it)) }.map { ProxyIds.idOf(it)!! }
        }
    }

    /** The refusal of a list that holds records the caller may not see. */
    fun incomplete(permission: EntityPermission<*>): PermissionDeniedException {
        val paths = (policy.grant(permission) as? Access.Conditional)?.conditions.orEmpty().flatMap { it.paths() }.map { it.toString() }.distinct()
        return policy.denied(permission, "The list holds records you cannot read. Narrow it by a filter" + (if (paths.isEmpty()) "" else " on ${paths.joinToString(" or ")}") + ", or read it through its parent")
    }

    /** Whether the [filter] leaves only records whose ids the caller already knows. */
    fun namesIds(d: ApiDescriptor<*>, filter: Map<String, Any?>?): Boolean = listOf(BaseEntity::id.name) in facts(d, filter)

    /** The values the [filter] leaves possible, for the fields it compares with `eq`, `in` or `isNull: true` at the top level or inside `and`. */
    @Suppress("UNCHECKED_CAST")
    private fun facts(d: ApiDescriptor<*>, filter: Map<String, Any?>?, path: List<String> = emptyList()): Map<List<String>, Set<Any?>> {
        val out = HashMap<List<String>, Set<Any?>>()
        fun add(at: List<String>, values: Set<Any?>) { out.merge(at, values) { a, b -> a intersect b } }
        for ((key, value) in filter.orEmpty()) {
            if (value == null || key == "or" || key == "not") continue
            if (key == "and") {
                (value as List<Map<String, Any?>>).forEach { part -> facts(d, part, path).forEach(::add) }
                continue
            }
            val field = d.fields.firstOrNull { it.name == key } ?: continue
            if (field.kind == ApiKind.ENTITY) facts(registry().entity(field.typeName), value as Map<String, Any?>, path + key).forEach(::add)
            else for ((name, operand) in value as Map<String, Any?>) {
                if (operand == null) continue
                if (name == "isNull" && operand == true) add(path + key, setOf(null))
                if (name != "eq" && name != "in") continue
                val converted = operations.getValue(name).converted(operand, entityManager.metamodel.entity(d.entityClass).getAttribute(key).javaType)
                add(path + key, (converted as? Collection<*> ?: listOf(converted)).map { if (it is Enum<*>) it.name else it }.toSet())
            }
        }
        return out
    }

    /** The value of the sort key of [entity], as stored in the cursor. */
    @Suppress("UNCHECKED_CAST")
    internal fun keyValue(entity: Any, key: OrderKey): Any? {
        var current: Any? = entity
        var d = registry().descriptorOf(entity)!!
        for ((i, name) in key.chain.withIndex()) {
            val field = d.field(name)
            current = (field as ApiField<Any>).read(current!!)
            if (current == null) return null
            if (i < key.chain.lastIndex) d = registry().entity(field.typeName)
        }
        return if (current is Enum<*>) current.ordinal else current
    }

    // ---- joins

    /** The joins of one query: every to-one path is joined once (as a fetch when the query selects entities). */
    internal inner class Joins(private val root: From<*, *>, private val fetch: Boolean) {
        private val joined = HashMap<List<String>, From<*, *>>()

        fun at(path: List<String>): From<*, *> {
            if (path.isEmpty()) return root
            return joined.getOrPut(path) {
                val parent = at(path.dropLast(1))
                if (fetch) parent.fetch<Any, Any>(path.last(), JoinType.LEFT) as From<*, *> else parent.join<Any, Any>(path.last(), JoinType.LEFT)
            }
        }

        fun plan(plan: LoadPlan, prefix: List<String> = emptyList()) {
            for ((name, inner) in plan.refs) {
                at(prefix + name)
                plan(inner, prefix + name)
            }
        }
    }

    // ---- filters

    @Suppress("UNCHECKED_CAST")
    internal fun predicate(d: ApiDescriptor<*>, filter: Map<String, Any?>, joins: Joins, path: List<String> = emptyList()): Predicate? {
        val cb = builder
        val parts = ArrayList<Predicate>()
        for ((key, value) in filter) {
            if (value == null) continue
            when (key) {
                "and" -> parts += cb.and(*(value as List<Map<String, Any?>>).mapNotNull { predicate(d, it, joins, path) }.toTypedArray())
                "or" -> parts += cb.or(*(value as List<Map<String, Any?>>).mapNotNull { predicate(d, it, joins, path) }.toTypedArray())
                "not" -> predicate(d, value as Map<String, Any?>, joins, path)?.let { parts += cb.not(it) }
                else -> {
                    metaFilter(d, key, value, joins, path)?.let { parts += it; continue }
                    val field = d.fields.firstOrNull { it.name == key } ?: throw BadRequestException("Unknown filter field $key")
                    if (field.kind == ApiKind.ENTITY) predicate(registry().entity(field.typeName), value as Map<String, Any?>, joins, path + key)?.let { parts += it }
                    else {
                        requireReachable(d, field, path.isNotEmpty())
                        parts += operationsOf(joins.at(path).get<Any>(key), value as Map<String, Any?>)
                    }
                }
            }
        }
        return if (parts.isEmpty()) null else cb.and(*parts.toTypedArray())
    }

    /** `has<Name>Meta`: whether the holder has the meta, as one `IN` condition of the list query. */
    private fun metaFilter(d: ApiDescriptor<*>, key: String, value: Any, joins: Joins, path: List<String>): Predicate? {
        val meta = registry().manifest.entities.firstOrNull { it.meta?.holder == d.name && "has" + it.meta.field.replaceFirstChar { c -> c.uppercase() } == key } ?: return null
        val cb = builder
        val type = registry().entity(meta.name).entityClass
        val holders = cb.createQuery(UUID::class.java).subquery(UUID::class.java)
        val root = holders.from(type)
        holders.select(root.get<Any>("holder").get<UUID>(BaseEntity::id.name))
        val has = joins.at(path).get<UUID>(BaseEntity::id.name).`in`(holders)
        return if (value == true) has else cb.not(has)
    }

    private fun operationsOf(path: Expression<Any>, ops: Map<String, Any?>): List<Predicate> {
        val cb = builder
        val out = ArrayList<Predicate>()
        for ((name, value) in ops) {
            if (name == "isNull") {
                if (value != null) out += if (value == true) cb.isNull(path) else cb.isNotNull(path)
                continue
            }
            if (value == null) continue
            val op = operations[name] ?: throw BadRequestException("Unknown filter operation $name")
            val type = path.javaType
            out += op.predicate(cb, path, op.converted(value, type))
        }
        return out
    }

    /** The field and text of a search operation of the top-level filter: results are ranked by it when the client sorts by nothing. */
    private fun searchOf(d: ApiDescriptor<*>, filter: Map<String, Any?>?): Pair<String, String>? {
        filter ?: return null
        for ((key, value) in filter) {
            val search = ((value as? Map<*, *>)?.get("search") as? String) ?: continue
            if (d.fields.any { it.name == key && it.kind == ApiKind.STRING }) return key to search
        }
        return null
    }

    // ---- pages

    private class Window(val size: Int, val forward: Boolean, val offset: Int?, val after: String?, val before: String?)

    private fun window(args: PageArgs): Window {
        if ((args.offset != null || args.limit != null) && (args.first != null || args.after != null || args.last != null || args.before != null)) {
            throw BadRequestException("offset and limit cannot be combined with first, after, last and before")
        }
        if (args.first != null && args.last != null) throw BadRequestException("first and last cannot be combined")
        val requested = args.first ?: args.last ?: args.limit
        if (requested != null && requested < 0) throw BadRequestException("The page size cannot be negative")
        if (args.offset != null && args.offset < 0) throw BadRequestException("offset cannot be negative")
        val size = requested ?: properties.defaultPageSize
        if (size > properties.maxPageSize) throw BadRequestException("The page size $size is above the maximum of ${properties.maxPageSize}")
        return Window(size, args.last == null && args.before == null, args.offset, args.after, args.before)
    }

    /** Reads one page of [d]; [base] adds a condition (the parent of a relation). */
    fun <E : Any> page(d: ApiDescriptor<E>, args: PageArgs, plan: LoadPlan, base: ((From<*, *>, HibernateCriteriaBuilder) -> Predicate)? = null): PageData<E> = reads.readOnly {
        val w = window(args)
        val cb = builder
        val ranked = if (args.orderBy.isEmpty()) searchOf(d, args.filter) else null
        if (ranked != null && (args.after != null || args.before != null)) throw BadRequestException("Results sorted by search relevance support offset and limit only")
        val keys = if (ranked != null) listOf(OrderKey(listOf("id"), false)) else keys(d, args.orderBy)
        val query = cb.createQuery(d.entityClass)
        val root = query.from(d.entityClass)
        val joins = Joins(root, fetch = true)
        joins.plan(plan)
        val where = ArrayList<Predicate>()
        base?.invoke(root, cb)?.let { where += it }
        args.filter?.let { predicate(d, it, joins) }?.let { where += it }
        val exprs = keys.map { keyExpression(joins, it) }
        val backward = !w.forward
        val cursor = if (w.forward) w.after else w.before
        if (cursor != null) where += cursorPredicate(keys, exprs, Cursors.decode(cursor, keys), backward)
        query.select(root).where(*where.toTypedArray())
        val orders = ArrayList<Order>()
        if (ranked != null) orders += cb.desc(cb.searchRank(root.get(ranked.first), ranked.second))
        keys.forEachIndexed { i, key -> orders += direction(cb, exprs[i], key.descending != backward) }
        query.orderBy(orders)
        val typed = entityManager.createQuery(query).setMaxResults(w.size + 1)
        w.offset?.let { typed.firstResult = it }
        val rows = typed.resultList
        val more = rows.size > w.size
        var items = rows.take(w.size)
        if (backward) items = items.reversed()
        val cursors = items.map { item -> if (ranked != null) null else Cursors.encode(keys, keys.map { k -> keyValue(item as Any, k) }) }
        PageData(items, cursors, hasNext = if (backward) args.before != null else more, hasPrevious = if (backward) more else (args.offset ?: 0) > 0 || args.after != null)
    }

    /** The number of rows the filter selects, ignoring the page. */
    fun <E : Any> count(d: ApiDescriptor<E>, args: PageArgs, base: ((From<*, *>, HibernateCriteriaBuilder) -> Predicate)? = null): Long = reads.readOnly {
        val cb = builder
        val query = cb.createQuery(Long::class.javaObjectType)
        val root = query.from(d.entityClass)
        val joins = Joins(root, fetch = false)
        val where = ArrayList<Predicate>()
        base?.invoke(root, cb)?.let { where += it }
        args.filter?.let { predicate(d, it, joins) }?.let { where += it }
        query.select(cb.count(root)).where(*where.toTypedArray())
        entityManager.createQuery(query).singleResult
    }

    private fun direction(cb: HibernateCriteriaBuilder, expr: Expression<*>, descending: Boolean): Order =
        if (descending) cb.desc(expr, true) else cb.asc(expr, false)

    /** The expression a key sorts by; enums sort by the order of their constants, not by name. */
    @Suppress("UNCHECKED_CAST")
    internal fun keyExpression(joins: Joins, key: OrderKey): Expression<*> {
        val path = joins.at(key.chain.dropLast(1)).get<Any>(key.chain.last())
        if (!path.javaType.isEnum) return path
        val cb = builder
        val constants = path.javaType.enumConstants as Array<Enum<*>>
        // ponytail: a CASE per row; a database enum type would sort natively but costs a migration per constant.
        var chained = cb.selectCase<Int>().`when`(cb.equal(path, constants.first()), constants.first().ordinal)
        for (c in constants.drop(1)) chained = chained.`when`(cb.equal(path, c), c.ordinal)
        return chained.otherwise(cb.nullLiteral(Int::class.javaObjectType))
    }

    private fun cursorPredicate(keys: List<OrderKey>, exprs: List<Expression<*>>, raw: List<String?>, before: Boolean): Predicate {
        val cb = builder
        val values = try {
            exprs.mapIndexed { i, e -> Values.convert(raw[i], e.javaType) }
        } catch (_: RuntimeException) {
            throw InvalidCursorException("The cursor is damaged")
        }
        val alternatives = ArrayList<Predicate>()
        for (i in keys.indices) {
            val ands = ArrayList<Predicate>()
            for (j in 0 until i) ands += if (values[j] == null) cb.isNull(exprs[j]) else cb.equal(exprs[j], values[j])
            ands += strictlyAfter(cb, exprs[i], keys[i].descending != before, values[i]) ?: continue
            alternatives += cb.and(*ands.toTypedArray())
        }
        return if (alternatives.isEmpty()) cb.disjunction() else cb.or(*alternatives.toTypedArray())
    }

    /** Rows that come after [value] in the sorting (ASC puts NULL last, DESC first), or null when nothing does. */
    @Suppress("UNCHECKED_CAST")
    private fun strictlyAfter(cb: HibernateCriteriaBuilder, expr: Expression<*>, descending: Boolean, value: Any?): Predicate? {
        val e = expr as Expression<Comparable<Any>>
        return if (descending) {
            if (value == null) cb.isNotNull(e) else cb.lessThan(e, value as Comparable<Any>)
        } else {
            if (value == null) null else cb.or(cb.greaterThan(e, value as Comparable<Any>), cb.isNull(e))
        }
    }

    // ---- relations of many parents

    /** At most the page size of children of every parent: one statement with a window function for the whole batch. */
    @Suppress("UNCHECKED_CAST")
    fun <E : Any> windows(d: ApiDescriptor<E>, parentAttribute: String, parentIds: Collection<UUID>, args: PageArgs, plan: LoadPlan): Map<UUID, PageData<E>> = reads.readOnly {
        val size = window(args).size
        val cb = builder
        val keys = keys(d, args.orderBy)

        val inner = cb.createTupleQuery()
        val innerRoot = inner.from(d.entityClass)
        val innerJoins = Joins(innerRoot, fetch = false)
        val parentId = innerRoot.get<Any>(parentAttribute).get<UUID>(BaseEntity::id.name)
        val windowSpec = cb.createWindow().partitionBy(parentId).orderBy(*keys.map { direction(cb, keyExpression(innerJoins, it), it.descending) }.toTypedArray())
        inner.multiselect(innerRoot.get<UUID>(BaseEntity::id.name).alias("row_id"), parentId.alias("parent_id"), cb.rowNumber(windowSpec).alias("row_number"))
        val innerWhere = ArrayList<Predicate>()
        innerWhere += parentId.`in`(parentIds)
        args.filter?.let { predicate(d, it, innerJoins) }?.let { innerWhere += it }
        inner.where(*innerWhere.toTypedArray())

        val outer = cb.createTupleQuery()
        val numbered: JpaRoot<jakarta.persistence.Tuple> = outer.from(outer.with(inner))
        val entity = outer.from(d.entityClass)
        // The cursors read the sort keys from the loaded rows, so the references they go through are fetched too.
        Joins(entity, fetch = true).apply { plan(plan) }.also { joins -> keys.forEach { joins.at(it.chain.dropLast(1)) } }
        outer.multiselect(entity, entity.get<Any>(parentAttribute).get<UUID>(BaseEntity::id.name))
        outer.where(cb.equal(entity.get<UUID>(BaseEntity::id.name), numbered.get<UUID>("row_id")), cb.le(numbered.get<Long>("row_number"), (size + 1).toLong()))
        outer.orderBy(cb.asc(numbered.get<UUID>("parent_id")), cb.asc(numbered.get<Long>("row_number")))
        val rows = entityManager.createQuery(outer).resultList.groupBy({ it.get(1, UUID::class.java) }, { it.get(0) as E })
        parentIds.associateWith { id ->
            val all = rows[id].orEmpty()
            val items = all.take(size)
            PageData(items, items.map { Cursors.encode(keys, keys.map { k -> keyValue(it, k) }) }, all.size > size, false)
        }
    }

    /** Counts of the children of every parent with the filter of [args]. */
    fun <E : Any> countsPerParent(d: ApiDescriptor<E>, parentAttribute: String, parentIds: Collection<UUID>, args: PageArgs): Map<UUID, Long> = reads.readOnly {
        val cb = builder
        val query = cb.createTupleQuery()
        val root = query.from(d.entityClass)
        val joins = Joins(root, fetch = false)
        val parentId = root.get<Any>(parentAttribute).get<UUID>(BaseEntity::id.name)
        val where = ArrayList<Predicate>()
        where += parentId.`in`(parentIds)
        args.filter?.let { predicate(d, it, joins) }?.let { where += it }
        query.multiselect(parentId, cb.count(root)).where(*where.toTypedArray()).groupBy(parentId)
        parentIds.associateWith { 0L } + entityManager.createQuery(query).resultList.associate { it.get(0, UUID::class.java) to (it.get(1) as Number).toLong() }
    }

    /** Entities by id in one statement; ids that do not exist, or that the caller may not read, are missing from the result. */
    @Suppress("UNCHECKED_CAST")
    fun <E : Any> byIds(d: ApiDescriptor<E>, ids: Collection<UUID>): Map<UUID, E> = reads.readOnly {
        if (ids.isEmpty()) return@readOnly emptyMap()
        val cb = builder
        val query = cb.createQuery(d.entityClass)
        val root = query.from(d.entityClass)
        val where = listOfNotNull(root.get<UUID>(BaseEntity::id.name).`in`(ids), Joins(root, fetch = false).let { joins -> policy.predicate(Perms.read(d.name), root, cb, query, joins::at) })
        query.select(root).where(*where.toTypedArray())
        entityManager.createQuery(query).resultList.associateBy { (it as BaseEntity).id }
    }

    /** One entity by id, or null when it does not exist or the caller may not read it; without any read grant the caller is refused. */
    fun <E : Any> byId(d: ApiDescriptor<E>, id: UUID): E? = reads.readOnly {
        policy.requireGrant(Perms.read(d.name))
        if (policy.grant(Perms.read(d.name)) == Access.Unconditional) entityManager.find(d.entityClass, id) else byIds(d, listOf(id))[id]
    }

    /** [filter] for one loaded entity: what a subscription checks every change with. */
    internal fun matcher(d: ApiDescriptor<*>, filter: Map<String, Any?>): EntityMatcher {
        validateFilter(d, filter)
        return MatcherCompiler(registry(), operations) { owner, field -> entityManager.metamodel.entity(owner.entityClass).getAttribute(field).javaType }.compile(d, filter)
    }

    /** Checks field names, reachability and restricted-field rights of [filter] without hitting the database. */
    @Suppress("UNCHECKED_CAST")
    private fun validateFilter(d: ApiDescriptor<*>, filter: Map<String, Any?>, crossed: Boolean = false) {
        for ((key, value) in filter) {
            if (value == null) continue
            when (key) {
                "and", "or" -> (value as List<Map<String, Any?>>).forEach { validateFilter(d, it, crossed) }
                "not" -> validateFilter(d, value as Map<String, Any?>, crossed)
                else -> {
                    val isMeta = registry().manifest.entities.any {
                        it.meta?.holder == d.name && "has" + it.meta.field.replaceFirstChar { c -> c.uppercase() } == key
                    }
                    if (isMeta) continue
                    val field = d.fields.firstOrNull { it.name == key } ?: throw BadRequestException("Unknown filter field $key")
                    if (field.kind == ApiKind.ENTITY) {
                        validateFilter(registry().entity(field.typeName), value as Map<String, Any?>, crossed = true)
                    } else {
                        requireReachable(d, field, crossed)
                    }
                }
            }
        }
    }
}
