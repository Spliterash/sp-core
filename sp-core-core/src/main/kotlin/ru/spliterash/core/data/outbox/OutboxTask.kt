package ru.spliterash.core.data.outbox

import java.time.Duration
import kotlin.math.min
import kotlin.math.pow

/**
 * Work that must happen after a commit and be repeated until it succeeds. Declare it as a Spring bean; it is registered
 * with the scheduler automatically. Queue it with [Outbox.afterCommit] from a domain case.
 */
interface OutboxTask<T : Any> {
    /** Unique name of the task type, stored in `scheduled_tasks.task_name`. */
    val name: String

    /** Type of the task data; it is stored as JSON. */
    val dataType: Class<T>

    /** `true`: [execute] runs in its own transaction. `false`: the task manages transactions itself (HTTP calls to providers). */
    val transactional: Boolean get() = true

    val retry: RetryPolicy get() = RetryPolicy.DEFAULT

    fun execute(data: T)
}

/** Pause before the next attempt: [initialDelay] after the first failure, multiplied after each next one, never above [maxDelay]. */
data class RetryPolicy(val initialDelay: Duration, val multiplier: Double, val maxDelay: Duration) {
    /** The pause after a failure that follows [previousFailures] earlier consecutive failures. */
    fun delayAfter(previousFailures: Int): Duration {
        val millis = initialDelay.toMillis() * multiplier.pow(previousFailures.coerceAtMost(MAX_EXPONENT))
        return Duration.ofMillis(min(millis, maxDelay.toMillis().toDouble()).toLong())
    }

    companion object {
        private const val MAX_EXPONENT = 60

        /** 10 s, 20 s, 40 s ... up to 1 hour. The task is never dropped: issuing and receipts must not be lost. */
        val DEFAULT = RetryPolicy(Duration.ofSeconds(10), 2.0, Duration.ofHours(1))
    }
}
