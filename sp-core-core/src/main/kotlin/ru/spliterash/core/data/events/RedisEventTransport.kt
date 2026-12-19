package ru.spliterash.core.data.events

import io.micrometer.core.instrument.Counter
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.data.redis.connection.Message
import org.springframework.data.redis.connection.MessageListener
import org.springframework.data.redis.core.StringRedisTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * The JSON message of the Redis channel `<prefix>:<spring.application.name>:events`. [v] is the version of this format:
 * a receiver skips a message of a version it does not know.
 */
data class EventMessage(
    val v: Int,
    val origin: String,
    val eventId: String,
    val topic: String,
    val kind: ChangeKind,
    val entityType: String? = null,
    val entityId: UUID? = null,
    val version: Long? = null,
    val occurredAt: Instant,
    val data: JsonNode? = null,
) {
    // A JSON `null` is read as a NullNode, not as no value.
    fun toNotification() = ChangeNotification(topic, kind, entityType, entityId, version, occurredAt, data?.takeUnless { it.isNull })

    companion object {
        const val CURRENT_VERSION = 1

        fun of(origin: String, n: ChangeNotification) =
            EventMessage(CURRENT_VERSION, origin, UUID.randomUUID().toString(), n.topic, n.kind, n.entityType, n.entityId, n.version, n.occurredAt, n.data)
    }
}

/**
 * Sends notifications to the other instances through Redis Pub/Sub. At most once, in the order of this instance. It never blocks the
 * committing thread and never throws into it: a failure is logged and counted in `sp_core_events_publish_failures`.
 */
class RedisEventTransport(
    private val template: StringRedisTemplate,
    private val mapper: JsonMapper,
    private val channel: String,
    private val instanceId: String,
    private val maxMessageBytes: Int,
    private val failures: Counter,
) : EventTransport, DisposableBean {
    private val sender = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue(QUEUE_SIZE)) { task ->
        Thread(task, "sp-core-events-redis").apply { isDaemon = true }
    }

    override fun publish(notification: ChangeNotification) {
        try {
            val json = mapper.writeValueAsString(EventMessage.of(instanceId, notification))
            require(json.toByteArray().size <= maxMessageBytes) { "Event '${notification.topic}' is bigger than $maxMessageBytes bytes" }
            sender.execute { send(json) }
        } catch (e: IllegalArgumentException) {
            fail(e)
        } catch (e: RejectedExecutionException) {
            fail(e)
        }
    }

    private fun send(json: String) {
        try {
            template.convertAndSend(channel, json)
        } catch (e: Exception) {
            fail(e)
        }
    }

    private fun fail(e: Exception) {
        failures.increment()
        log.error("Publishing an event to Redis channel {} failed: {}", channel, e.message)
    }

    override fun destroy() {
        sender.shutdown()
        sender.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS)
    }

    private companion object {
        val log = LoggerFactory.getLogger(RedisEventTransport::class.java)
        const val QUEUE_SIZE = 10_000
        const val SHUTDOWN_WAIT_SECONDS = 5L
    }
}

/** Delivers the messages of other instances to the local subscribers. Messages it cannot understand are skipped, never fatal. */
class RedisEventReceiver(
    private val mapper: JsonMapper,
    private val bus: LocalEventBus,
    private val instanceId: String,
) : MessageListener {
    override fun onMessage(message: Message, pattern: ByteArray?) {
        try {
            val tree = mapper.readTree(message.body)
            val version = tree.get("v")?.asInt(-1) ?: -1
            if (version != EventMessage.CURRENT_VERSION) return log.warn("Skipped a Redis event of format version {}", version)
            val event = mapper.treeToValue(tree, EventMessage::class.java)
            if (event.origin == instanceId) return
            bus.publish(event.toNotification())
        } catch (e: Exception) {
            log.warn("Skipped an unreadable Redis event: {}", e.message)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(RedisEventReceiver::class.java)
    }
}
