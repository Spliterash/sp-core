package ru.spliterash.core.graphql

import ru.spliterash.core.data.events.ChangeKind
import java.time.Instant
import java.util.UUID

/** One event delivered by a built-in `on<Entity>` subscription. */
class EntityEventValue(
    val entity: Any?,
    val id: UUID,
    val kind: ChangeKind,
    val occurredAt: Instant,
    val version: Int?,
)
