package ru.spliterash.core.data.events

import org.hibernate.Hibernate
import org.springframework.context.ApplicationEvent
import org.springframework.core.ResolvableType
import org.springframework.core.ResolvableTypeProvider

/** An entity is about to be deleted. */
class EntityDeletedEvent<T : Any>(val entity: T) : ApplicationEvent(entity), ResolvableTypeProvider {
    override fun getResolvableType(): ResolvableType = ResolvableType.forClassWithGenerics(javaClass, Hibernate.getClass(entity))
}
