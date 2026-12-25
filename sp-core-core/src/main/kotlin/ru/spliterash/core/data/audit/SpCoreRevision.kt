package ru.spliterash.core.data.audit

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.SequenceGenerator
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.envers.RevisionEntity
import org.hibernate.envers.RevisionNumber
import org.hibernate.envers.RevisionTimestamp
import org.hibernate.type.SqlTypes
import java.time.Instant
import java.util.UUID

/**
 * One revision per transaction that changed audited entities: who ([authorId], `null` for the system), in which request,
 * in which [changeGroupId], and which entity types. `authorId` has no foreign key: audit must never block deleting an account.
 */
@Entity
@Table(name = "revinfo", schema = "history", indexes = [Index(columnList = "changeGroupId")])
@RevisionEntity(SpCoreRevisionListener::class)
open class SpCoreRevision {
    @Id
    @RevisionNumber
    @GeneratedValue(generator = "revinfo_seq")
    @SequenceGenerator(name = "revinfo_seq", sequenceName = "revinfo_seq", schema = "history", allocationSize = 50)
    open var rev: Long = 0

    @RevisionTimestamp
    @Column(nullable = false)
    open lateinit var occurredAt: Instant

    open var authorId: UUID? = null

    open var requestId: String? = null

    @Column(nullable = false)
    open lateinit var changeGroupId: UUID

    @JdbcTypeCode(SqlTypes.ARRAY)
    open var entityTypes: Array<String> = emptyArray()
}
