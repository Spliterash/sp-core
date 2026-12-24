package ru.spliterash.core.statemachine

import com.github.kagkarlsson.scheduler.task.AbstractTask
import com.github.kagkarlsson.scheduler.task.CompletionHandler
import com.github.kagkarlsson.scheduler.task.DeadExecutionHandler
import com.github.kagkarlsson.scheduler.task.ExecutionContext
import com.github.kagkarlsson.scheduler.task.TaskInstance
import org.slf4j.LoggerFactory
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * The one scheduler task of all state timers (`sp-core.state-timeout`, instance `<Machine>:<entityId>`). A run is a short transaction:
 * check the state, the entry and the deadline, then fire `StateTimeout` through the table of the machine.
 */
class StateTimeoutTask(
    private val registry: () -> StateMachineRegistry,
    private val timers: () -> StateTimers,
    private val transactions: PlatformTransactionManager,
    clock: Clock,
) : AbstractTask<StateTimeoutData>(StateTimers.TASK, StateTimeoutData::class.java, TimerFailureHandler(clock), DeadExecutionHandler.ReviveDeadExecution()) {
    // A timer is always queued with its own time (StateTimers), never through the task.
    override fun schedulableInstance(id: String) = com.github.kagkarlsson.scheduler.task.SchedulableTaskInstance(instance(id), Instant.EPOCH)

    override fun schedulableInstance(id: String, data: StateTimeoutData) = com.github.kagkarlsson.scheduler.task.SchedulableTaskInstance(instance(id, data), Instant.EPOCH)

    override fun execute(taskInstance: TaskInstance<StateTimeoutData>, executionContext: ExecutionContext): CompletionHandler<StateTimeoutData> {
        val machine = registry().byName[taskInstance.id.substringBefore(':')]
        val entityId = UUID.fromString(taskInstance.id.substringAfter(':'))
        if (machine == null) {
            log.warn("The timer {} belongs to a machine this application does not have; it is dropped", taskInstance.id)
            return CompletionHandler.OnCompleteRemove()
        }
        timers().running.set(taskInstance.id)
        try {
            val dropped = TransactionTemplate(transactions).execute { machine.onTimer(entityId, taskInstance.data) }
            // What happens to the task is decided in the transaction that ends it, not by what the run saw.
            return CompletionHandler { complete, operations ->
                TransactionTemplate(transactions).executeWithoutResult {
                    val next = machine.nextTimer(entityId, dropped)
                    if (next == null) operations.remove() else operations.reschedule(complete, next.first, next.second)
                }
            }
        } finally {
            timers().running.remove()
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(StateTimeoutTask::class.java)
    }
}
