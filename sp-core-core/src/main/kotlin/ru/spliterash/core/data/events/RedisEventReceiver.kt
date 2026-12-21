package ru.spliterash.core.data.events

import org.slf4j.LoggerFactory
import org.springframework.data.redis.connection.Message
import org.springframework.data.redis.connection.MessageListener
import tools.jackson.databind.json.JsonMapper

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
