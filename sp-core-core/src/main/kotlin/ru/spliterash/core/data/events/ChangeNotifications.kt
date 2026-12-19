package ru.spliterash.core.data.events

import org.slf4j.LoggerFactory
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import reactor.core.publisher.BufferOverflowStrategy
import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class ChangeKind { CREATED, UPDATED, DELETED, DOMAIN }

/**
 * What subscribers are told after a commit: a reference to what changed, never the entity itself (rights and lazy
 * associations must not leak). A subscriber reloads the entity with its own rights.
 */
data class ChangeNotification(
    val topic: String,
    val kind: ChangeKind,
    val entityType: String? = null,
    val entityId: UUID? = null,
    val version: Long? = null,
    val occurredAt: Instant,
    /** JSON of a domain event; `null` for entity changes. */
    val data: JsonNode? = null,
) {
    companion object {
        fun entityTopic(entityType: String) = "entity.$entityType"
    }
}

/** The entity types that have subscribers (filled from the GraphQL schema); changes of other types are not published at all. */
class SubscriptionSources {
    private val types = ConcurrentHashMap.newKeySet<String>()

    fun register(vararg entityTypes: String) {
        types += entityTypes
    }

    fun contains(entityType: String) = entityType in types
}

/** Delivery of notifications to subscribers of this instance: one multicast sink per topic. */
class LocalEventBus(private val subscriberBuffer: Int) {
    private val sinks = ConcurrentHashMap<String, Sinks.Many<ChangeNotification>>()

    fun publish(notification: ChangeNotification) {
        val sink = sinks[notification.topic] ?: return
        // A sink accepts one emitter at a time.
        synchronized(sink) { sink.tryEmitNext(notification) }
    }

    /**
     * The notifications of [topic]. Every subscriber has its own buffer: when it falls behind the oldest events are dropped
     * (and logged), it never blocks the publisher or the other subscribers.
     */
    fun subscribe(topic: String): Flux<ChangeNotification> =
        sinks.computeIfAbsent(topic) { Sinks.many().multicast().directBestEffort() }.asFlux()
            .onBackpressureBuffer(subscriberBuffer, { dropped -> log.warn("Slow subscriber of {} lost {}", topic, dropped) }, BufferOverflowStrategy.DROP_OLDEST)

    private companion object {
        val log = LoggerFactory.getLogger(LocalEventBus::class.java)
    }
}

/** Where a notification goes besides the local bus: nowhere ([LocalOnlyTransport]) or to the other instances (Redis). */
fun interface EventTransport {
    fun publish(notification: ChangeNotification)
}

object LocalOnlyTransport : EventTransport {
    override fun publish(notification: ChangeNotification) = Unit
}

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
    fun entityChanged(entityType: String, id: UUID, version: Long?, kind: ChangeKind) {
        if (!sources.contains(entityType)) return
        publish(ChangeNotification(ChangeNotification.entityTopic(entityType), kind, entityType, id, version, clock.instant()))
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

/** The way a domain case publishes an event for subscribers: `postCommit.publish("match.finished", data)`. */
class PostCommit(private val notifier: ChangeNotifier) {
    fun publish(topic: String, data: Any) = notifier.domainEvent(topic, data)
}
