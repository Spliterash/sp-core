package ru.spliterash.core.data.events

import jakarta.persistence.EntityManagerFactory
import org.hibernate.engine.spi.SessionFactoryImplementor
import org.hibernate.event.service.spi.EventListenerRegistry
import org.hibernate.event.spi.EventType
import org.hibernate.event.spi.PostCommitDeleteEventListener
import org.hibernate.event.spi.PostCommitInsertEventListener
import org.hibernate.event.spi.PostCommitUpdateEventListener
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.persister.entity.EntityPersister
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.SmartInitializingSingleton
import tools.jackson.databind.JsonNode
import java.util.UUID

/** Turns Hibernate's post-commit events into notifications: only successful commits, and any change, not only those of CRUD cases. */
class HibernateChangeListener(
    private val notifier: ChangeNotifier,
    private val snapshots: EntitySnapshots,
    private val entityManagerFactory: EntityManagerFactory,
) : PostCommitInsertEventListener, PostCommitUpdateEventListener, PostCommitDeleteEventListener, SmartInitializingSingleton {
    private val log = LoggerFactory.getLogger(HibernateChangeListener::class.java)

    override fun afterSingletonsInstantiated() {
        val registry = entityManagerFactory.unwrap(SessionFactoryImplementor::class.java).serviceRegistry.getService(EventListenerRegistry::class.java)!!
        registry.appendListeners(EventType.POST_COMMIT_INSERT, this)
        registry.appendListeners(EventType.POST_COMMIT_UPDATE, this)
        registry.appendListeners(EventType.POST_COMMIT_DELETE, this)
    }

    override fun onPostInsert(event: PostInsertEvent) = notify(event.persister, event.id, event.entity, ChangeKind.CREATED, null)

    override fun onPostUpdate(event: PostUpdateEvent) = notify(event.persister, event.id, event.entity, ChangeKind.UPDATED, null)

    override fun onPostDelete(event: PostDeleteEvent) = notify(event.persister, event.id, event.entity, ChangeKind.DELETED, snapshot(event))

    override fun onPostInsertCommitFailed(event: PostInsertEvent) = Unit

    override fun onPostUpdateCommitFailed(event: PostUpdateEvent) = Unit

    override fun onPostDeleteCommitFailed(event: PostDeleteEvent) = Unit

    override fun requiresPostCommitHandling(persister: EntityPersister) = true

    private fun notify(persister: EntityPersister, id: Any?, entity: Any, kind: ChangeKind, snapshot: JsonNode?) {
        val uuid = id as? UUID ?: return
        val version = (persister.getVersion(entity) as? Number)?.toLong()
        notifier.entityChanged(persister.jpaEntityName ?: return, uuid, version, kind, snapshot)
    }

    private fun snapshot(event: PostDeleteEvent): JsonNode? {
        if (!notifier.wants(event.persister.jpaEntityName ?: return null)) return null
        return try {
            snapshots.capture(event.persister, event.deletedState ?: return null)
        } catch (e: RuntimeException) {
            // The deletion is committed: its subscribers lose the last state, the caller must not get an error.
            log.error("The last state of a deleted {} could not be taken", event.persister.jpaEntityName, e)
            null
        }
    }
}
