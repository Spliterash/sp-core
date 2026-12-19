package ru.spliterash.core.data.audit

import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.SequenceGenerator
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.envers.EntityTrackingRevisionListener
import org.hibernate.envers.RevisionEntity
import org.hibernate.envers.RevisionNumber
import org.hibernate.envers.RevisionTimestamp
import org.hibernate.envers.RevisionType
import org.hibernate.type.SqlTypes
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.support.StaticListableBeanFactory
import ru.spliterash.core.data.entity.Uuid7
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * One revision per transaction that changed audited entities: who ([authorId], `null` for the system), in which request,
 * in which [changeGroupId], and which entity types. `authorId` has no foreign key: audit must never block deleting an account.
 */
@Entity
@Table(name = "revinfo", schema = "history", indexes = [Index(name = "revinfo_change_group_idx", columnList = "changeGroupId")])
@RevisionEntity(SpCoreRevisionListener::class)
open class SpCoreRevision {
    @Id
    @RevisionNumber
    @GeneratedValue(generator = "revinfo_seq")
    @SequenceGenerator(name = "revinfo_seq", sequenceName = "revinfo_seq", schema = "history", allocationSize = 50)
    open var rev: Long = 0

    @RevisionTimestamp
    open lateinit var occurredAt: Instant

    open var authorId: UUID? = null

    open var requestId: String? = null

    open lateinit var changeGroupId: UUID

    @JdbcTypeCode(SqlTypes.ARRAY)
    open var entityTypes: Array<String> = emptyArray()
}

/**
 * Fills the revision. Envers creates it through Spring, so it can use the application clock. The no-argument constructor
 * is for the reference schema builder: Envers creates the listener directly there and it never runs.
 */
class SpCoreRevisionListener @Autowired constructor(
    private val clock: Clock,
    private val context: ObjectProvider<AuditContextProvider>,
) : EntityTrackingRevisionListener {
    constructor() : this(Clock.systemUTC(), StaticListableBeanFactory().getBeanProvider(AuditContextProvider::class.java))

    override fun newRevision(revisionEntity: Any) {
        val revision = revisionEntity as SpCoreRevision
        // Envers has already set the system time; the application clock is the one tests can move.
        revision.occurredAt = clock.instant()
        val provider = context.ifAvailable
        revision.authorId = provider?.authorId()
        revision.requestId = provider?.requestId()
        revision.changeGroupId = ChangeGroup.current() ?: Uuid7.next()
    }

    override fun entityChanged(entityClass: Class<*>, entityName: String, entityId: Any?, revisionType: RevisionType, revisionEntity: Any) {
        val revision = revisionEntity as SpCoreRevision
        if (entityClass.simpleName !in revision.entityTypes) revision.entityTypes += entityClass.simpleName
    }
}
