package ru.spliterash.core.templates

import jakarta.persistence.EntityManager
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.api.CustomConnection
import ru.spliterash.core.graphql.api.CustomConnectionProvider
import java.util.UUID

/** `generated<Type>s` of an instance: what the template made, by key, loaded for a batch of instances with one query per type. */
class TemplateConnections(private val store: TemplateStore, private val entityManager: EntityManager, private val descriptors: List<ApiDescriptor<*>>) : CustomConnectionProvider {
    // The registry reads this while it is built, so the names come from the descriptors, not from the registry.
    override val connections: List<CustomConnection> by lazy {
        store.registry.templates.values.flatMap { info ->
            info.generates.mapNotNull { type ->
                val entity = descriptors.firstOrNull { it.entityClass == type.java } ?: return@mapNotNull null
                CustomConnection(info.instanceName, "generated" + entity.plural.replaceFirstChar { it.uppercase() }, entity.name) { parents -> load(type.java, parents.map { Props.idOf(it)!! }) }
            }
        }
    }

    private fun load(type: Class<*>, ids: List<UUID>): Map<UUID, List<Any>> {
        val link = Props.linkName(type)!!
        val cb = entityManager.criteriaBuilder
        @Suppress("UNCHECKED_CAST")
        val query = cb.createQuery(type as Class<Any>)
        val root = query.from(type)
        query.select(root).where(root.get<Any>(link).get<Any>("instance").get<UUID>("id").`in`(ids)).orderBy(cb.asc(root.get<Any>(link).get<String>("key")))
        return entityManager.createQuery(query).resultList.groupBy { Props.idOf(Props.link(it)!!.instance)!! }
    }
}
