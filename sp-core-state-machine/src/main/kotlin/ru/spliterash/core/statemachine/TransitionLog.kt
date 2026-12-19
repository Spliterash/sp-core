package ru.spliterash.core.statemachine

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EntityManager
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import org.slf4j.MDC
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.graphql.scheduled.OperationAuthor
import java.util.UUID

/**
 * One executed transition; one table for all machines, without a foreign key (the journal outlives the entity). It is read-only in
 * the API: an entity whose machine keeps a journal gets the `transitions` connection of these rows.
 */
@Entity
@Api(name = "StateTransition", plural = "stateTransitions")
@Table(name = "state_transition_log")
class StateTransitionLog : BaseEntity() {
    @Column(length = 128)
    lateinit var machine: String
    lateinit var entityId: UUID

    @Column(length = 128)
    lateinit var event: String

    @Column(length = 64)
    lateinit var fromState: String

    @Column(length = 64)
    lateinit var toState: String

    @JdbcTypeCode(SqlTypes.ARRAY)
    var guards: List<String> = emptyList()
    var authorId: UUID? = null

    @Column(length = 64)
    var requestId: String? = null
}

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
