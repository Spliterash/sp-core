package ru.spliterash.core.graphql.api

import java.util.UUID

/** The id of a reference without loading it: a Hibernate proxy knows its id. */
object ProxyIds {
    fun idOf(entity: Any?): UUID? = when (entity) {
        null -> null
        is org.hibernate.proxy.HibernateProxy -> entity.hibernateLazyInitializer.identifier as UUID
        is ru.spliterash.core.data.entity.BaseEntity -> entity.id
        else -> error("not an entity: $entity")
    }
}
