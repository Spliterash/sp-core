package ru.spliterash.core.data.audit

import ru.spliterash.core.data.entity.BaseEntity
import java.util.UUID

/**
 * One record of a change group that is being undone.
 *
 * @property kind what the group did to the record: a created one is deleted, a deleted one is created again.
 * @property revision the revision whose state the record goes back to; there is none for a created one.
 */
class RollbackStep(val type: Class<BaseEntity>, val id: UUID, val kind: RevisionKind, val revision: Long)
