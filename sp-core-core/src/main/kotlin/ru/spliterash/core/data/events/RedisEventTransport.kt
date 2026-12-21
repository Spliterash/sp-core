package ru.spliterash.core.data.events

import io.micrometer.core.instrument.Counter
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.data.redis.core.StringRedisTemplate
import tools.jackson.databind.json.JsonMapper
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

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
