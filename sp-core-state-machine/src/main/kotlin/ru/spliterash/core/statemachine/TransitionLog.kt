package ru.spliterash.core.statemachine

import jakarta.persistence.EntityManager
import org.slf4j.MDC
import ru.spliterash.core.graphql.scheduled.OperationAuthor
import java.util.UUID

/** Writes the journal row in the transaction of the transition: a rollback takes it back, an ignored event writes nothing. */
class TransitionLog(private val entityManager: EntityManager, private val author: () -> OperationAuthor?) {
    fun write(machine: String, entityId: UUID, event: String, from: String, to: String, guards: List<String>) {
        entityManager.persist(
            StateTransitionLog().also {
                it.machine = machine
                it.entityId = entityId
                it.event = event
                it.fromState = from
                it.toState = to
                it.guards = guards
                it.authorId = author()?.current()
                it.requestId = MDC.get(REQUEST_ID)
            },
        )
    }

    companion object {
        /** The MDC key of the id of the request (set by the web layer, the test kit and the observability module). */
        const val REQUEST_ID = "request.id"
    }
}
