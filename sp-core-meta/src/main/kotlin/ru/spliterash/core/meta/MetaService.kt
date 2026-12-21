package ru.spliterash.core.meta

import jakarta.persistence.EntityManager
import org.springframework.context.ApplicationEventPublisher
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.query.get

/** The meta of a holder for application code: the same tables the API reads. Runs in the transaction of the caller. */
@Transactional(propagation = Propagation.MANDATORY)
open class MetaService(private val entityManager: EntityManager, private val events: ApplicationEventPublisher) {
    open fun <M : MetaEntity<*>> find(type: Class<M>, holder: BaseEntity): M? {
        val cb = entityManager.criteriaBuilder
        val query = cb.createQuery(type)
        val root = query.from(type)
        query.select(root).where(cb.equal(root.get(MetaEntity<*>::holder), holder))
        return entityManager.createQuery(query).resultList.firstOrNull()
    }

    open fun exists(type: Class<out MetaEntity<*>>, holder: BaseEntity): Boolean = find(type, holder) != null

    /** Stores the meta; a second meta of the same type for the holder breaks the unique constraint of the database. */
    open fun <M : MetaEntity<*>> attach(meta: M): M {
        entityManager.persist(meta)
        entityManager.flush()
        events.publishEvent(MetaAttached(meta))
        return meta
    }

    /** Writes the changes made to a meta that was read in this transaction. */
    open fun <M : MetaEntity<*>> update(meta: M): M {
        val changed = changedProperties(meta)
        entityManager.flush()
        events.publishEvent(MetaUpdated(meta, changed))
        return meta
    }

    /** The names of the properties that differ from the state the meta was loaded with. */
    private fun changedProperties(meta: Any): List<String> {
        val session = entityManager.unwrap(org.hibernate.engine.spi.SharedSessionContractImplementor::class.java)
        val entry = session.persistenceContext.getEntry(meta) ?: return emptyList()
        val persister = entry.persister
        val dirty = persister.findDirty(persister.getValues(meta), entry.loadedState, meta, session) ?: return emptyList()
        return dirty.map { persister.propertyNames[it] }
    }

    open fun detach(meta: MetaEntity<*>) {
        entityManager.remove(meta)
        entityManager.flush()
        events.publishEvent(MetaDetached(meta))
    }
}
