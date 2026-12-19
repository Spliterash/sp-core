package ru.spliterash.core.statemachine

import jakarta.persistence.EntityManagerFactory
import org.hibernate.engine.spi.SessionFactoryImplementor
import org.hibernate.event.service.spi.EventListenerRegistry
import org.hibernate.event.spi.EventType
import org.hibernate.event.spi.PersistContext
import org.hibernate.event.spi.PersistEvent
import org.hibernate.event.spi.PersistEventListener
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.persister.entity.EntityPersister
import org.springframework.beans.factory.SmartInitializingSingleton

/**
 * All machines of the application. At startup it gives them their services, checks every table (a machine with an error stops the
 * context, naming the machine and the state) and hooks creation of entities: a new entity of a machine starts in its initial state.
 */
class StateMachineRegistry(
    machines: List<StateMachine<*, *, *>>,
    private val runtime: StateMachineRuntime,
    private val entityManagerFactory: EntityManagerFactory,
) : SmartInitializingSingleton {
    val byName: Map<String, StateMachine<*, *, *>> = machines.associateBy { it.name }
    private val byEntity: Map<Class<*>, StateMachine<*, *, *>> = machines.associateBy { it.entityClass }

    /** The machine of an entity class (a subclass of the declared entity counts), or null. */
    fun forEntity(type: Class<*>): StateMachine<*, *, *>? {
        var c: Class<*>? = type
        while (c != null) {
            byEntity[c]?.let { return it }
            c = c.superclass
        }
        return null
    }

    override fun afterSingletonsInstantiated() {
        val problems = ArrayList<String>()
        for (machine in byName.values) {
            machine.attach(runtime)
            val definition = try {
                machine.definition
            } catch (e: Exception) {
                problems += "${machine.name}: define() failed: ${e.message}"
                continue
            }
            problems += TransitionTableVerifier.verify(machine.name, definition)
            if (definition.timers.isNotEmpty() && runtime.timers == null) problems += "${machine.name}: has timers, but db-scheduler is not enabled"
        }
        if (problems.isNotEmpty()) throw StateMachineConfigurationException("State machines are invalid:\n" + problems.joinToString("\n") { " - $it" })
        val listeners = entityManagerFactory.unwrap(SessionFactoryImplementor::class.java).serviceRegistry.getService(EventListenerRegistry::class.java)!!
        val listener = StateHolderListener(this)
        listeners.prependListeners(EventType.PERSIST, listener)
        listeners.prependListeners(EventType.PERSIST_ONFLUSH, listener)
        listeners.appendListeners(EventType.POST_INSERT, listener)
    }
}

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
