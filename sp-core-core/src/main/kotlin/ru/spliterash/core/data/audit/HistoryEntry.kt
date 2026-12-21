package ru.spliterash.core.data.audit

import java.time.Instant
import java.util.UUID

/**
 * One step of the history of a record: who changed it, when, what changed, and the state after the change ([snapshot]).
 * [changedFields] lists the fields an update touched; for a creation it is empty (everything is new).
 */
data class HistoryEntry<E>(
    val revision: Long,
    val occurredAt: Instant,
    val authorId: UUID?,
    val requestId: String?,
    val changeGroupId: UUID,
    val kind: RevisionKind,
    val version: Int?,
    val changedFields: Set<String>,
    /** For a deletion: the last state before it. */
    val snapshot: E,
)
