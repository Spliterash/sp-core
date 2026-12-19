package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import org.hibernate.envers.Audited
import org.hibernate.engine.spi.SessionImplementor
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.events.ChangeKind
import ru.spliterash.core.data.events.ChangeNotifier
import java.util.UUID
import kotlin.reflect.KProperty1

/**
 * Atomic counters: one `UPDATE ... SET x = x + :delta`, no read, no conflict between concurrent callers.
 *
 * The statement bypasses the persistence context, `@Version` (the version is not bumped: that is the point of a hot
 * counter) and Envers, so it is refused for audited entities. A copy of the record loaded in the current transaction is
 * refreshed afterwards.
 */
class Counters(private val entityManager: EntityManager, private val notifier: ChangeNotifier? = null) {
    /** Adds [delta] to [property] of the record [id]; returns false when there is no such record. */
    fun <E : BaseEntity, N : Number> increment(type: Class<E>, id: UUID, property: KProperty1<E, N>, delta: N): Boolean {
        require(!type.isAnnotationPresent(Audited::class.java)) {
            "increment is not allowed on audited entity ${type.simpleName}: the bulk update would bypass its history"
        }
        val builder = entityManager.criteriaBuilder
        val update = builder.createCriteriaUpdate(type)
        val root = update.from(type)
        val path = root.get<N>(property.name)
        update.set(path, builder.sum(path, delta))
        update.where(builder.equal(root.get<UUID>(BaseEntity::id.name), id))
        val rows = entityManager.createQuery(update).executeUpdate()
        refreshLoaded(type, id)
        // Hibernate's post-commit listeners do not see a bulk update, so the subscribers are told here.
        if (rows > 0) notifier?.entityChangedAfterCommit(entityManager.metamodel.entity(type).name, id, null, ChangeKind.UPDATED)
        return rows > 0
    }

    private fun <E : BaseEntity> refreshLoaded(type: Class<E>, id: UUID) {
        val session = entityManager.unwrap(SessionImplementor::class.java)
        val persister = session.factory.mappingMetamodel.getEntityDescriptor(type)
        val loaded: Any? = session.persistenceContext.getEntity(session.generateEntityKey(id, persister))
        if (loaded != null) entityManager.refresh(loaded)
    }
}
