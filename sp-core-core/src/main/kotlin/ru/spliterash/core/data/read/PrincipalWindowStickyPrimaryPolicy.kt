package ru.spliterash.core.data.read

import ru.spliterash.core.data.audit.AuditContextProvider
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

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
