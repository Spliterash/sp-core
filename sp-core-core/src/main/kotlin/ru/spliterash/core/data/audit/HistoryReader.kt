package ru.spliterash.core.data.audit

import jakarta.persistence.EntityManager
import org.hibernate.envers.AuditReaderFactory
import org.hibernate.envers.RevisionType
import org.hibernate.envers.query.AuditEntity
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.read.ReadTransactions
import java.time.Instant
import java.util.UUID

enum class RevisionKind { CREATED, UPDATED, DELETED }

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

/** Reads the history of audited entities with Envers' query API. */
class HistoryReader(private val entityManager: EntityManager, private val reads: ReadTransactions) {
    /** The revisions of a record from the newest to the oldest; [offset] and [limit] page through them. */
    fun <E : Any> history(type: Class<E>, id: UUID, offset: Int = 0, limit: Int = DEFAULT_PAGE): List<HistoryEntry<E>> = reads.readOnly {
        val query = AuditReaderFactory.get(entityManager).createQuery().forRevisionsOfEntityWithChanges(type, true)
            .add(AuditEntity.id().eq(id))
            .addOrder(AuditEntity.revisionNumber().desc())
            .setFirstResult(offset)
            .setMaxResults(limit)
        query.resultList.map { row ->
            val columns = row as Array<*>
            val revision = columns[1] as SpCoreRevision
            @Suppress("UNCHECKED_CAST")
            val entity = columns[0] as E
            HistoryEntry(
                revision = revision.rev,
                occurredAt = revision.occurredAt,
                authorId = revision.authorId,
                requestId = revision.requestId,
                changeGroupId = revision.changeGroupId,
                kind = when (columns[2] as RevisionType) {
                    RevisionType.ADD -> RevisionKind.CREATED
                    RevisionType.MOD -> RevisionKind.UPDATED
                    RevisionType.DEL -> RevisionKind.DELETED
                },
                version = (entity as? BaseEntity)?.version,
                // The version changes with every revision; it is not something somebody edited.
                changedFields = (columns[3] as Collection<*>).map { it.toString() }.toSet() - BaseEntity::version.name,
                snapshot = entity,
            )
        }
    }

    private companion object {
        const val DEFAULT_PAGE = 50
    }
}
