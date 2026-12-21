package ru.spliterash.core.data.outbox

import java.time.Duration
import kotlin.math.min
import kotlin.math.pow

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
