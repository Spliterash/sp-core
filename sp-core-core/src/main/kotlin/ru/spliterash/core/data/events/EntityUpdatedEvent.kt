package ru.spliterash.core.data.events

import org.hibernate.Hibernate
import org.springframework.context.ApplicationEvent
import org.springframework.core.ResolvableType
import org.springframework.core.ResolvableTypeProvider

/** An entity has changed: [before] is a detached copy of its state before the change, [entity] is the current one. */
class EntityUpdatedEvent<T : Any>(val entity: T, val before: T) : ApplicationEvent(entity), ResolvableTypeProvider {
    override fun getResolvableType(): ResolvableType = ResolvableType.forClassWithGenerics(javaClass, Hibernate.getClass(entity))
}
