package ru.spliterash.core.data.audit

import org.hibernate.envers.EntityTrackingRevisionListener
import org.hibernate.envers.RevisionType
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.support.StaticListableBeanFactory
import ru.spliterash.core.data.entity.Uuid7
import java.time.Clock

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
