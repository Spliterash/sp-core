package ru.spliterash.core.statemachine

import jakarta.persistence.EntityManager
import org.springframework.beans.factory.ObjectProvider
import ru.spliterash.core.graphql.Manifest
import ru.spliterash.core.graphql.api.ProxyIds
import ru.spliterash.core.graphql.api.CustomConnection
import ru.spliterash.core.graphql.api.CustomConnectionProvider
import java.time.Instant
import java.util.UUID

/**
 * The `transitions` connection of every entity whose machine keeps a journal: the rows of `state_transition_log` of the machine and
 * the entity, newest first, loaded for a whole batch of parents with one query. The build declares the connection (KSP), this
 * class serves it.
 */
class TransitionsConnections(
    private val machines: ObjectProvider<StateMachineRegistry>,
    private val manifest: ObjectProvider<Manifest>,
    private val entityManager: EntityManager,
) : CustomConnectionProvider {
    override val connections: List<CustomConnection> by lazy {
        val manifest = manifest.ifAvailable ?: return@lazy emptyList()
        val registry = machines.ifAvailable ?: return@lazy emptyList()
        registry.byName.values.filter { it.logged }.mapNotNull { machine ->
            val parent = manifest.entities.firstOrNull { it.className == machine.entityClass.name } ?: return@mapNotNull null
            CustomConnection(parent.name, "transitions", "StateTransition") { parents -> load(machine.name, parents.map { ProxyIds.idOf(it)!! }) }
        }
    }

    private fun load(machine: String, ids: List<UUID>): Map<UUID, List<Any>> {
        val cb = entityManager.criteriaBuilder
        val query = cb.createQuery(StateTransitionLog::class.java)
        val root = query.from(StateTransitionLog::class.java)
        query.select(root).where(cb.equal(root.get<String>("machine"), machine), root.get<UUID>("entityId").`in`(ids))
            .orderBy(cb.desc(root.get<Instant>("createdAt")), cb.desc(root.get<UUID>("id")))
        return entityManager.createQuery(query).resultList.groupBy { it.entityId }
    }
}
