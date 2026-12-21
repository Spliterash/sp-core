package ru.spliterash.core.statemachine

import org.hibernate.event.spi.PersistContext
import org.hibernate.event.spi.PersistEvent
import org.hibernate.event.spi.PersistEventListener
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.persister.entity.EntityPersister

/** Puts a new entity of a machine into its initial state, and queues its timer once the insert has given it a row. */
@Suppress("UNCHECKED_CAST")
internal class StateHolderListener(private val registry: StateMachineRegistry) : PersistEventListener, PostInsertEventListener {
    override fun onPersist(event: PersistEvent) = initialize(event.getObject())

    override fun onPersist(event: PersistEvent, createdAlready: PersistContext) = initialize(event.getObject())

    private fun initialize(entity: Any?) {
        if (entity !is StateHolder<*>) return
        (registry.forEntity(entity.javaClass) as StateMachine<ru.spliterash.core.data.entity.BaseEntity, *, *>?)?.initialize(entity as ru.spliterash.core.data.entity.BaseEntity)
    }

    override fun onPostInsert(event: PostInsertEvent) {
        val entity = event.entity
        if (entity !is StateHolder<*>) return
        (registry.forEntity(entity.javaClass) as StateMachine<ru.spliterash.core.data.entity.BaseEntity, *, *>?)?.afterCreate(entity as ru.spliterash.core.data.entity.BaseEntity)
    }

    override fun requiresPostCommitHandling(persister: EntityPersister): Boolean = false
}
