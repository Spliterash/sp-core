package ru.spliterash.core.statemachine

import jakarta.persistence.Column
import jakarta.persistence.Entity
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.data.entity.BaseEntity
import java.util.UUID

/**
 * One executed transition; one table for all machines, without a foreign key (the journal outlives the entity). It is read-only in
 * the API: an entity whose machine keeps a journal gets the `transitions` connection of these rows.
 */
@Entity
@Api(name = "StateTransition", plural = "stateTransitions")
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
