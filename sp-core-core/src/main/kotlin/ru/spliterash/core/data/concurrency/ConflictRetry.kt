package ru.spliterash.core.data.concurrency

import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.ThreadLocalRandom

/** Runs internal operations again after a conflict; every attempt is its own transaction. */
class ConflictRetry(transactionManager: PlatformTransactionManager) {
    private val required = TransactionTemplate(transactionManager)

    /**
     * Runs [block] in a new transaction up to [attempts] times while it fails with a version conflict, a deadlock, a
     * serialization failure or a lock timeout, pausing 20-200 ms (random) between attempts. The last failure is thrown.
     * Calling it inside a transaction is a mistake: rolling back one attempt would roll back the caller's work too.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T> retryOnConflict(attempts: Int = 3, block: () -> T): T {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw IllegalTransactionStateException("retryOnConflict must not be called inside a transaction")
        }
        require(attempts >= 1) { "attempts must be positive" }
        var last: Throwable? = null
        for (attempt in 1..attempts) {
            try {
                return required.execute { block() } as T
            } catch (e: Throwable) {
                if (!Conflicts.isRetryable(e)) throw e
                last = e
                if (attempt < attempts) Thread.sleep(ThreadLocalRandom.current().nextLong(PAUSE_MIN_MS, PAUSE_MAX_MS + 1))
            }
        }
        throw last!!
    }

    private companion object {
        const val PAUSE_MIN_MS = 20L
        const val PAUSE_MAX_MS = 200L
    }
}
