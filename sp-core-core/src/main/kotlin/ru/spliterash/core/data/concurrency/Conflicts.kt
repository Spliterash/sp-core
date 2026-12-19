package ru.spliterash.core.data.concurrency

import jakarta.persistence.OptimisticLockException
import org.hibernate.StaleObjectStateException
import org.hibernate.StaleStateException
import org.springframework.dao.OptimisticLockingFailureException
import java.sql.SQLException

/** Which failures mean "somebody else was faster": a retry in a new transaction can succeed. */
object Conflicts {
    /** serialization failure, deadlock, lock not available (lock timeout). */
    private val RETRYABLE_SQL_STATES = setOf("40001", "40P01", "55P03")

    fun isRetryable(error: Throwable): Boolean = generateSequence(error) { it.cause?.takeIf { c -> c !== it } }.take(MAX_DEPTH).any {
        it is OptimisticLockException || it is OptimisticLockingFailureException || it is StaleObjectStateException ||
            it is StaleStateException || (it is SQLException && it.sqlState in RETRYABLE_SQL_STATES)
    }

    private const val MAX_DEPTH = 20
}
