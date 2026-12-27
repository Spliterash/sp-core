package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.ParameterExpression
import jakarta.persistence.criteria.Path
import jakarta.persistence.metamodel.SingularAttribute
import org.hibernate.Hibernate
import org.hibernate.engine.spi.SessionImplementor
import org.hibernate.engine.spi.SharedSessionContractImplementor
import org.hibernate.envers.Audited
import org.hibernate.id.uuid.UuidVersion7Strategy
import org.hibernate.metamodel.mapping.BasicValuedMapping
import org.hibernate.query.QueryParameter
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import org.hibernate.query.criteria.JpaConflictUpdateAction
import org.hibernate.type.BasicType
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.events.ChangeKind
import ru.spliterash.core.data.events.ChangeNotifier
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.reflect.KProperty1

/**
 * `INSERT ... ON CONFLICT` in one statement, built with the Criteria API.
 *
 * A new row gets a UUIDv7, `version = 0` and `createdAt`/`updatedAt` from the application clock; an update gets
 * `version + 1` and a new `updatedAt`. Like [Counters] it bypasses the persistence context and Envers and is refused
 * for audited entities. The instance passed in is only a carrier of values: it is not managed afterwards.
 */
class Upserts(private val entityManager: EntityManager, private val clock: Clock, private val notifier: ChangeNotifier? = null) {
    /** Inserts [entity] unless a row with the same values of [conflictOn] exists: true when inserted, false when it was already there. */
    fun <E : BaseEntity> insertIfAbsent(entity: E, vararg conflictOn: String): Boolean =
        execute(listOf(entity), conflictOn.toList(), onConflict = null) == 1

    /** Inserts [entity] or, on conflict over [conflictOn], overwrites the attributes [update] of the existing row. */
    fun <E : BaseEntity> upsert(entity: E, conflictOn: List<String>, update: Collection<String>) {
        require(update.isNotEmpty()) { "upsert needs attributes to update, use insertIfAbsent otherwise" }
        execute(listOf(entity), conflictOn) { action, _, root, excluded ->
            update.forEach { action.set<Any>(root.get<Any>(it), excluded.get<Any>(it) as Expression<Any>) }
        }
    }

    /**
     * Inserts [entities] in batches; on conflict over [conflictOn] the value of [counter] is added to the stored one. A key
     * must not repeat within one call. Rows are locked in the order given: sort them the same way everywhere to avoid deadlocks.
     */
    fun <E : BaseEntity, N : Number> insertOrAdd(entities: List<E>, conflictOn: List<String>, counter: KProperty1<E, N>) {
        entities.chunked(BATCH).forEach { batch ->
            execute(batch, conflictOn) { action, builder, root, excluded ->
                action.set<Any>(root.get<Any>(counter.name), builder.sum(root.get<N>(counter.name), excluded.get<N>(counter.name)) as Expression<Any>)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <E : BaseEntity> execute(entities: List<E>, conflictOn: List<String>, onConflict: ((JpaConflictUpdateAction<E>, HibernateCriteriaBuilder, Path<E>, Path<E>) -> Unit)?): Int {
        val type = Hibernate.getClass(entities.first()) as Class<E>
        require(!type.isAnnotationPresent(Audited::class.java)) {
            "upsert is not allowed on audited entity ${type.simpleName}: the statement would bypass its history"
        }
        require(conflictOn.isNotEmpty()) { "the conflict target must name at least one attribute" }
        val session = entityManager.unwrap(SessionImplementor::class.java)
        entities.forEach { stamp(it, session) }

        val builder = session.criteriaBuilder
        val insert = builder.createCriteriaInsertValues(type)
        val root = insert.target
        val attributes = entityManager.metamodel.entity(type).singularAttributes.filter { a -> entities.any { valueOf(it, a) != null } }
        insert.setInsertionTargetPaths(attributes.map { if (it.isAssociation) root.get<Any>(it.name).get<UUID>(BaseEntity::id.name) else root.get<Any>(it.name) })
        val bound = ArrayList<Triple<ParameterExpression<Any>, Any?, BasicType<Any>?>>()
        val columnTypes = attributes.associateWith { columnType(session, type, it) }
        insert.values(entities.map { entity ->
            builder.values(attributes.map { attribute ->
                val value = valueOf(entity, attribute)
                val parameter = builder.parameter(if (attribute.isAssociation) UUID::class.java else attribute.javaType) as ParameterExpression<Any>
                bound += Triple(parameter, if (attribute.isAssociation) (value as BaseEntity?)?.id else value, columnTypes[attribute])
                parameter
            })
        })

        val conflict = insert.onConflict().conflictOnConstraintAttributes(*conflictOn.toTypedArray())
        if (onConflict == null) {
            conflict.onConflictDoNothing()
        } else {
            val action = conflict.onConflictDoUpdate()
            val excluded = conflict.excludedRoot
            onConflict(action, builder, root, excluded)
            action.set<Int>(root.get<Int>(BaseEntity::version.name), builder.sum(root.get<Int>(BaseEntity::version.name), 1) as Expression<Int>)
            action.set<Any>(root.get<Any>(BaseEntity::updatedAt.name), excluded.get<Any>(BaseEntity::updatedAt.name) as Expression<Any>)
        }
        val query = session.createMutationQuery(insert)
        bound.forEach { (parameter, value, column) ->
            if (column == null) query.setParameter(parameter, value) else query.setParameter(parameter as QueryParameter<Any>, value, column)
        }
        val rows = query.executeUpdate()
        if (rows > 0) entities.forEach { notifySubscribers(type, it, conflictOn) }
        return rows
    }

    // Without the type of the column Hibernate binds a JSON attribute as bytea.
    @Suppress("UNCHECKED_CAST")
    private fun columnType(session: SessionImplementor, type: Class<*>, attribute: SingularAttribute<*, *>): BasicType<Any>? {
        if (attribute.isAssociation) return null
        val mapping = session.factory.mappingMetamodel.getEntityDescriptor(type).findAttributeMapping(attribute.name)
        return (mapping as? BasicValuedMapping)?.jdbcMapping as? BasicType<Any>
    }

    // Hibernate's post-commit listeners do not see this statement. The row that won the conflict may not be the instance
    // we hold (an update), so its id and version are read back by the conflict key, and only if somebody subscribes.
    private fun <E : BaseEntity> notifySubscribers(type: Class<E>, entity: E, conflictOn: List<String>) {
        val name = entityManager.metamodel.entity(type).name
        if (notifier == null || !notifier.wants(name)) return
        val builder = entityManager.criteriaBuilder
        val query = builder.createTupleQuery()
        val root = query.from(type)
        query.multiselect(root.get<UUID>(BaseEntity::id.name), root.get<Int>(BaseEntity::version.name))
        query.where(*conflictOn.map {
            val value = valueOf(entity, entityManager.metamodel.entity(type).getSingularAttribute(it))
            if (value == null) builder.isNull(root.get<Any>(it)) else builder.equal(root.get<Any>(it), value)
        }.toTypedArray())
        val row = entityManager.createQuery(query).resultList.singleOrNull() ?: return
        val version = row.get(1, Number::class.java).toLong()
        notifier.entityChangedAfterCommit(name, row.get(0, UUID::class.java), version, if (version == 0L) ChangeKind.CREATED else ChangeKind.UPDATED)
    }

    private fun stamp(entity: BaseEntity, session: SharedSessionContractImplementor) {
        if (runCatching { entity.id }.isFailure) entity.id = UuidVersion7Strategy.INSTANCE.generateUuid(session)
        val now = clock.instant().truncatedTo(ChronoUnit.MICROS)
        entity.version = 0
        entity.createdAt = now
        entity.updatedAt = now
    }

    private fun valueOf(entity: Any, attribute: SingularAttribute<*, *>): Any? = when (val member = attribute.javaMember) {
        is Field -> member.apply { isAccessible = true }.get(entity)
        is Method -> member.apply { isAccessible = true }.invoke(entity)
        else -> error("cannot read attribute ${attribute.name}")
    }

    private companion object {
        /** Keeps a statement far from the driver's limit of 65535 parameters. */
        const val BATCH = 1000
    }
}
