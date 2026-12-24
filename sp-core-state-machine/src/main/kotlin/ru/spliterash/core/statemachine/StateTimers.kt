package ru.spliterash.core.statemachine

import com.github.kagkarlsson.scheduler.Scheduler
import com.github.kagkarlsson.scheduler.exceptions.TaskInstanceCurrentlyExecutingException
import com.github.kagkarlsson.scheduler.exceptions.TaskInstanceNotFoundException
import com.github.kagkarlsson.scheduler.task.TaskInstance
import com.github.kagkarlsson.scheduler.task.TaskInstanceId
import java.time.Instant
import java.util.UUID

/**
 * Queues and cancels the timer tasks in the transaction of the transition: the scheduler writes through the connection of the
 * current transaction, so a rollback takes the task back.
 */
class StateTimers(private val scheduler: () -> Scheduler) {
    /** The instance whose task is running in this thread: it reschedules itself through its completion handler. */
    internal val running = ThreadLocal<String?>()

    fun instanceId(machine: String, entityId: UUID) = "$machine:$entityId"

    /** Sets the timer of an entry into [state]; replaces the task of an earlier entry. [lockRow] locks the row of the entity until the commit. */
    fun enter(machine: String, entityId: UUID, state: String, enteredAt: Instant, deadline: Instant, lockRow: () -> Unit = {}) {
        val instance = instanceId(machine, entityId)
        if (running.get() == instance) return
        val data = StateTimeoutData(state, enteredAt)
        val id = TaskInstanceId.of(TASK, instance)
        val client = scheduler()
        fun queue() = if (client.getScheduledExecution(id).isPresent) client.reschedule(id, deadline, data) else client.schedule(TaskInstance(TASK, instance, data), deadline)
        try {
            queue()
        } catch (_: TaskInstanceCurrentlyExecutingException) {
            // A running task ends under the same lock: either it has ended by now, or it waits for this commit and takes the new deadline over.
            lockRow()
            try {
                queue()
            } catch (_: TaskInstanceCurrentlyExecutingException) {
            }
        }
    }

    /** Takes the timer back. A task that is running or already gone is not an error: a running timer finds out by itself. */
    fun exit(machine: String, entityId: UUID) {
        val instance = instanceId(machine, entityId)
        if (running.get() == instance) return
        try {
            scheduler().cancel(TaskInstanceId.of(TASK, instance))
        } catch (_: TaskInstanceCurrentlyExecutingException) {
        } catch (_: TaskInstanceNotFoundException) {
        }
    }

    companion object {
        const val TASK = "sp-core.state-timeout"
    }
}
