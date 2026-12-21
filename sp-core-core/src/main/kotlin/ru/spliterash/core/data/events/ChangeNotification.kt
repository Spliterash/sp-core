package ru.spliterash.core.data.events

import tools.jackson.databind.JsonNode
import java.time.Instant
import java.util.UUID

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
    /** JSON of a domain event, or a pre-delete field snapshot for [ChangeKind.DELETED]. */
    val data: JsonNode? = null,
) {
    companion object {
        fun entityTopic(entityType: String) = "entity.$entityType"
    }
}
