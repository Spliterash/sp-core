package ru.spliterash.core.graphql.scheduled

import ru.spliterash.core.data.outbox.OutboxTask
import java.util.UUID

/** The queue side of [ScheduledOperations]: a bean of this type is registered with the scheduler by sp-core-core. */
class ScheduledOperationTask(private val operations: () -> ScheduledOperations) : OutboxTask<UUID> {
    override val name = NAME
    override val dataType = UUID::class.java
    override val transactional = false

    override fun execute(data: UUID) = operations().run(data)

    companion object {
        const val NAME = "sp-core-scheduled-operation"

        /** What the outbox needs to queue the task: its name and data type. */
        val REFERENCE: OutboxTask<UUID> = object : OutboxTask<UUID> {
            override val name = NAME
            override val dataType = UUID::class.java
            override fun execute(data: UUID) = Unit
        }
    }
}
