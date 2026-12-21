package ru.spliterash.core.statemachine

import com.github.kagkarlsson.scheduler.task.ExecutionComplete
import com.github.kagkarlsson.scheduler.task.ExecutionOperations
import com.github.kagkarlsson.scheduler.task.FailureHandler
import org.slf4j.LoggerFactory
import ru.spliterash.core.data.outbox.RetryPolicy
import java.time.Clock
import java.time.Duration

/** Retries a failed run with a growing pause; the timer is never dropped. */
internal class TimerFailureHandler(private val clock: Clock) : FailureHandler<StateTimeoutData> {
    private val policy = RetryPolicy(Duration.ofSeconds(1), 2.0, Duration.ofMinutes(10))

    override fun onFailure(complete: ExecutionComplete, operations: ExecutionOperations<StateTimeoutData>) {
        val previous = complete.execution.consecutiveFailures
        val delay = policy.delayAfter(previous)
        log.warn("State timer {} failed {} time(s) in a row, retry in {}", complete.execution.taskInstance.id, previous + 1, delay, complete.cause.orElse(null))
        operations.reschedule(complete, clock.instant().plus(delay))
    }

    private companion object {
        val log = LoggerFactory.getLogger(TimerFailureHandler::class.java)
    }
}
