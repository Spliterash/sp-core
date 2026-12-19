package ru.spliterash.core.data.events

import jakarta.persistence.EntityManager
import org.hibernate.Hibernate
import org.hibernate.engine.spi.SessionImplementor
import org.springframework.context.ApplicationEvent
import org.springframework.context.ApplicationEventPublisher
import org.springframework.core.ResolvableType
import org.springframework.core.ResolvableTypeProvider
import ru.spliterash.core.data.entity.BaseEntity

/** An entity has been created. Listeners run synchronously in the transaction of the publisher, so a failing listener rolls it back. */
class EntityCreatedEvent<T : Any>(val entity: T) : ApplicationEvent(entity), ResolvableTypeProvider {
    override fun getResolvableType(): ResolvableType = ResolvableType.forClassWithGenerics(javaClass, Hibernate.getClass(entity))
}

/** An entity has changed: [before] is a detached copy of its state before the change, [entity] is the current one. */
class EntityUpdatedEvent<T : Any>(val entity: T, val before: T) : ApplicationEvent(entity), ResolvableTypeProvider {
    override fun getResolvableType(): ResolvableType = ResolvableType.forClassWithGenerics(javaClass, Hibernate.getClass(entity))
}

/** An entity is about to be deleted. */
class EntityDeletedEvent<T : Any>(val entity: T) : ApplicationEvent(entity), ResolvableTypeProvider {
    override fun getResolvableType(): ResolvableType = ResolvableType.forClassWithGenerics(javaClass, Hibernate.getClass(entity))
}

/**
 * Publishes the synchronous entity events. Listen with `@EventListener fun on(e: EntityCreatedEvent<Foo>)`, as the
 * project does for every domain event (not `@TransactionalEventListener`: a listener failure must roll back the operation).
 */
class EntityEvents(private val publisher: ApplicationEventPublisher, private val entityManager: EntityManager) {
    fun <T : Any> created(entity: T): T = entity.also { publisher.publishEvent(EntityCreatedEvent(it)) }

    fun <T : Any> deleted(entity: T) = publisher.publishEvent(EntityDeletedEvent(entity))

    /** Runs [change] on [entity] and publishes an update event that carries the state before it. */
    fun <T : BaseEntity> updated(entity: T, change: (T) -> Unit): T {
        val before = snapshot(entity)
        change(entity)
        publisher.publishEvent(EntityUpdatedEvent(entity, before))
        return entity
    }

    /** A detached shallow copy of the persistent state: associations stay references, collections are shared. */
    @Suppress("UNCHECKED_CAST")
    fun <T : BaseEntity> snapshot(entity: T): T {
        val session = entityManager.unwrap(SessionImplementor::class.java)
        val real = Hibernate.unproxy(entity) as T
        val persister = session.factory.mappingMetamodel.getEntityDescriptor(Hibernate.getClass(real))
        val copy = persister.instantiate(real.id, session) as T
        persister.setValues(copy, persister.getValues(real))
        return copy
    }
}
