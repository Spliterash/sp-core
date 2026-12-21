package ru.spliterash.core.data.events

import tools.jackson.databind.JsonNode
import java.time.Instant
import java.util.UUID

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
