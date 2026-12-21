package ru.spliterash.core.data.events

import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.util.UUID

/** Publishes notifications: to the local subscribers at once and then to the transport; a transport failure never reaches the caller. */
class ChangeNotifier(
    private val sources: SubscriptionSources,
    private val bus: LocalEventBus,
    private val transport: EventTransport,
    private val clock: Clock,
    private val mapper: JsonMapper,
) {
    /** Whether anybody subscribes to changes of [entityType]; helpers use it to skip extra reads. */
    fun wants(entityType: String) = sources.contains(entityType)

    /** A committed change of an entity (called by the Hibernate post-commit listeners). */
    fun entityChanged(entityType: String, id: UUID, version: Long?, kind: ChangeKind, snapshot: JsonNode? = null) {
        if (!sources.contains(entityType)) return
        publish(ChangeNotification(ChangeNotification.entityTopic(entityType), kind, entityType, id, version, clock.instant(), snapshot))
    }

    /** A change made behind Hibernate's back (counters, upserts): published after the commit, or now when there is no transaction. */
    fun entityChangedAfterCommit(entityType: String, id: UUID, version: Long?, kind: ChangeKind) {
        if (!sources.contains(entityType)) return
        afterCommit { entityChanged(entityType, id, version, kind) }
    }

    /** A domain event for [topic] after the commit of the current transaction; outside a transaction it is an error. */
    fun domainEvent(topic: String, data: Any) {
        check(TransactionSynchronizationManager.isSynchronizationActive()) { "postCommit.publish('$topic') needs a transaction" }
        val json = mapper.valueToTree<JsonNode>(data)
        afterCommit { publish(ChangeNotification(topic, ChangeKind.DOMAIN, occurredAt = clock.instant(), data = json)) }
    }

    fun publish(notification: ChangeNotification) {
        bus.publish(notification)
        transport.publish(notification)
    }

    private fun afterCommit(action: () -> Unit) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return action()
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCommit() = action()
        })
    }
}
