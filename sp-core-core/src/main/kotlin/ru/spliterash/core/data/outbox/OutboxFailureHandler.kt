package ru.spliterash.core.data.outbox

import com.github.kagkarlsson.scheduler.task.ExecutionComplete
import com.github.kagkarlsson.scheduler.task.ExecutionOperations
import com.github.kagkarlsson.scheduler.task.FailureHandler
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import java.time.Clock

/** Failure handler: waits as the task's [RetryPolicy] says, never deletes the task, logs and counts every failure. */
internal class OutboxFailureHandler(
    private val taskName: String,
    private val policy: () -> RetryPolicy,
    private val clock: Clock,
    private val meters: () -> MeterRegistry?,
) : FailureHandler<Any> {
    override fun onFailure(complete: ExecutionComplete, operations: ExecutionOperations<Any>) {
        val previous = complete.execution.consecutiveFailures
        val delay = policy().delayAfter(previous)
        log.warn("Outbox task {}:{} failed {} time(s) in a row, retry in {}", taskName, complete.execution.taskInstance.id, previous + 1, delay, complete.cause.orElse(null))
        meters()?.counter(FAILURES_METRIC, "task", taskName)?.increment()
        operations.reschedule(complete, clock.instant().plus(delay))
    }

    companion object {
        const val FAILURES_METRIC = "sp_core_outbox_failures"
        private val log = LoggerFactory.getLogger(OutboxFailureHandler::class.java)
    }
}
