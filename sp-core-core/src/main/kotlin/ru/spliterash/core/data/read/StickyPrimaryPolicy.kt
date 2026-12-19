package ru.spliterash.core.data.read

import org.springframework.transaction.TransactionExecution
import org.springframework.transaction.TransactionExecutionListener
import ru.spliterash.core.data.audit.AuditContextProvider
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Read-your-own-writes with a replica: after a user has written, their reads go to the primary for a while.
 * Replace the bean to keep the state elsewhere (for example in Redis when the backend runs in several instances).
 */
interface StickyPrimaryPolicy {
    /** Called after a transaction that is not read-only has committed, in the thread that committed it. */
    fun onCommittedWrite()

    /** Called when a connection is taken for a read-only transaction: `true` means "use the primary". */
    fun mustUsePrimary(): Boolean
}

/** Without a replica there is nothing to be consistent with, so there is no state. */
object NoopStickyPrimaryPolicy : StickyPrimaryPolicy {
    override fun onCommittedWrite() = Unit

    override fun mustUsePrimary() = false
}

/** Remembers the time of the last committed write of each author in memory (this instance only). */
class PrincipalWindowStickyPrimaryPolicy(
    private val window: Duration,
    private val clock: Clock,
    private val context: AuditContextProvider,
) : StickyPrimaryPolicy {
    private val lastWrite = ConcurrentHashMap<Any, Instant>()

    override fun onCommittedWrite() {
        val now = clock.instant()
        if (lastWrite.size >= PURGE_SIZE) lastWrite.values.removeIf { it.plus(window) <= now }
        lastWrite[key()] = now
    }

    override fun mustUsePrimary(): Boolean {
        val last = lastWrite[key()] ?: return false
        return last.plus(window) > clock.instant()
    }

    /** Unknown authors share one key: a write by the system is rare, and the safe answer is the primary. */
    private fun key(): Any = context.authorId() ?: ANONYMOUS

    private companion object {
        val ANONYMOUS = Any()
        const val PURGE_SIZE = 10_000
    }
}

/** Tells the policy about every committed transaction that wrote. */
class StickyPrimaryListener(private val policy: StickyPrimaryPolicy) : TransactionExecutionListener {
    override fun afterCommit(transaction: TransactionExecution, commitFailure: Throwable?) {
        if (commitFailure == null && !transaction.isReadOnly) policy.onCommittedWrite()
    }
}
