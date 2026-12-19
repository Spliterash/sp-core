package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.metamodel.Attribute
import jakarta.persistence.metamodel.SingularAttribute
import org.hibernate.Hibernate
import org.hibernate.engine.spi.SessionImplementor
import org.hibernate.engine.spi.SharedSessionContractImplementor
import org.hibernate.envers.Audited
import org.hibernate.id.uuid.UuidVersion7Strategy
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.events.ChangeKind
import ru.spliterash.core.data.events.ChangeNotifier
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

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
        execute(entity, conflictOn.toList(), update = null) == 1

    /** Inserts [entity] or, on conflict over [conflictOn], overwrites the attributes [update] of the existing row. */
    fun <E : BaseEntity> upsert(entity: E, conflictOn: List<String>, update: Collection<String>) {
        require(update.isNotEmpty()) { "upsert needs attributes to update, use insertIfAbsent otherwise" }
        execute(entity, conflictOn, update)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <E : BaseEntity> execute(entity: E, conflictOn: List<String>, update: Collection<String>?): Int {
        val type = Hibernate.getClass(entity) as Class<E>
        require(!type.isAnnotationPresent(Audited::class.java)) {
            "upsert is not allowed on audited entity ${type.simpleName}: the statement would bypass its history"
        }
        require(conflictOn.isNotEmpty()) { "the conflict target must name at least one attribute" }
        val session = entityManager.unwrap(SessionImplementor::class.java)
        stamp(entity, session)

        val builder = session.criteriaBuilder
        val insert = builder.createCriteriaInsertValues(type)
        val root = insert.target
        val paths = ArrayList<jakarta.persistence.criteria.Path<*>>()
        val values = ArrayList<jakarta.persistence.criteria.ParameterExpression<Any>>()
        val bound = ArrayList<Any>()
        for (attribute in entityManager.metamodel.entity(type).singularAttributes) {
            val value = valueOf(entity, attribute) ?: continue
            when (attribute.persistentAttributeType) {
                Attribute.PersistentAttributeType.MANY_TO_ONE, Attribute.PersistentAttributeType.ONE_TO_ONE -> {
                    paths += root.get<Any>(attribute.name).get<UUID>(BaseEntity::id.name)
                    values += builder.parameter(UUID::class.java) as jakarta.persistence.criteria.ParameterExpression<Any>
                    bound += (value as BaseEntity).id
                }
                else -> {
                    paths += root.get<Any>(attribute.name)
                    values += builder.parameter(attribute.javaType as Class<Any>)
                    bound += value
                }
            }
        }
        insert.setInsertionTargetPaths(paths)
        insert.values(builder.values(values))

        val conflict = insert.onConflict().conflictOnConstraintAttributes(*conflictOn.toTypedArray())
        if (update == null) {
            conflict.onConflictDoNothing()
        } else {
            val action = conflict.onConflictDoUpdate()
            val excluded = conflict.excludedRoot
            update.forEach { action.set<Any>(root.get<Any>(it), excluded.get<Any>(it) as jakarta.persistence.criteria.Expression<Any>) }
            action.set<Int>(root.get<Int>(BaseEntity::version.name), builder.sum(root.get<Int>(BaseEntity::version.name), 1) as jakarta.persistence.criteria.Expression<Int>)
            action.set<Any>(root.get<Any>(BaseEntity::updatedAt.name), excluded.get<Any>(BaseEntity::updatedAt.name) as jakarta.persistence.criteria.Expression<Any>)
        }
        val query = session.createMutationQuery(insert)
        values.forEachIndexed { i, parameter -> query.setParameter(parameter, bound[i]) }
        val rows = query.executeUpdate()
        if (rows > 0) notifySubscribers(type, entity, conflictOn)
        return rows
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
        query.where(*conflictOn.map { builder.equal(root.get<Any>(it), valueOf(entity, entityManager.metamodel.entity(type).getSingularAttribute(it))) }.toTypedArray())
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
}
