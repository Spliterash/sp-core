package ru.spliterash.core.data.audit

import jakarta.persistence.EntityManager
import org.hibernate.envers.AuditReaderFactory
import org.hibernate.envers.RevisionType
import org.hibernate.envers.query.AuditEntity
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.read.ReadTransactions
import java.util.UUID

/** Reads the history of audited entities with Envers' query API. */
class HistoryReader(private val entityManager: EntityManager, private val reads: ReadTransactions) {
    /** The revisions of a record (or of the whole entity table when [id] is null) from the newest to the oldest. */
    fun <E : Any> history(type: Class<E>, id: UUID? = null, offset: Int = 0, limit: Int = DEFAULT_PAGE): List<HistoryEntry<E>> = reads.readOnly {
        val query = AuditReaderFactory.get(entityManager).createQuery().forRevisionsOfEntityWithChanges(type, true)
        if (id != null) query.add(AuditEntity.id().eq(id))
        query.addOrder(AuditEntity.revisionNumber().desc())
            .setFirstResult(offset)
            .setMaxResults(limit)
        mapRows(query.resultList)
    }

    /** The same page of the history of every record in [ids], in two statements whatever their number. */
    fun <E : Any> histories(type: Class<E>, ids: Collection<UUID>, offset: Int = 0, limit: Int = DEFAULT_PAGE): Map<UUID, List<HistoryEntry<E>>> = reads.readOnly {
        val audit = AuditReaderFactory.get(entityManager)
        val pages = audit.createQuery().forRevisionsOfEntity(type, false, true)
            .add(AuditEntity.property(BaseEntity::id.name).`in`(ids))
            .addProjection(AuditEntity.id())
            .addProjection(AuditEntity.revisionNumber())
            .resultList.map { it as Array<*> }.groupBy({ it[0] as UUID }, { it[1] as Long })
            .mapValues { (_, revisions) -> revisions.sortedDescending().drop(offset).take(limit).toSet() }
        val revisions = pages.values.flatten().toSet()
        if (revisions.isEmpty()) return@readOnly emptyMap()
        val rows = audit.createQuery().forRevisionsOfEntityWithChanges(type, true)
            .add(AuditEntity.property(BaseEntity::id.name).`in`(ids))
            .add(AuditEntity.revisionNumber().`in`(revisions))
            .addOrder(AuditEntity.revisionNumber().desc())
            .resultList
        mapRows<E>(rows).groupBy { (it.snapshot as BaseEntity).id }.mapValues { (id, entries) -> entries.filter { it.revision in pages.getValue(id) } }
    }

    /** The revisions of children linked to [relatedId] through [relationProperty] (including deleted children), newest first. */
    fun <E : Any> historyByRelation(
        type: Class<E>,
        relationProperty: String,
        relatedId: UUID,
        offset: Int = 0,
        limit: Int = DEFAULT_PAGE,
    ): List<HistoryEntry<E>> = reads.readOnly {
        val query = AuditReaderFactory.get(entityManager).createQuery().forRevisionsOfEntityWithChanges(type, true)
            .add(AuditEntity.relatedId(relationProperty).eq(relatedId))
            .addOrder(AuditEntity.revisionNumber().desc())
            .setFirstResult(offset)
            .setMaxResults(limit)
        mapRows(query.resultList)
    }

    private fun <E : Any> mapRows(rows: List<*>): List<HistoryEntry<E>> = rows.map { row ->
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

    private companion object {
        const val DEFAULT_PAGE = 50
    }
}
