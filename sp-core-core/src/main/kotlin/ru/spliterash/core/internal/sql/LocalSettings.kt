package ru.spliterash.core.internal.sql

import jakarta.persistence.EntityManager
import org.hibernate.Session
import java.time.Duration

/** Transaction-local PostgreSQL settings; the only plain SQL text of the data layer lives in this package. */
object LocalSettings {
    /** Runs [block] with `lock_timeout` limited to [timeout] for the rest of the current transaction part, then restores it. */
    fun <T> withLockTimeout(entityManager: EntityManager, timeout: Duration, block: () -> T): T {
        val session = entityManager.unwrap(Session::class.java)
        val previous = session.doReturningWork { c ->
            c.createStatement().use { s -> s.executeQuery("select current_setting('lock_timeout')").use { rs -> rs.next(); rs.getString(1) } }
        }
        setLockTimeout(session, "${timeout.toMillis()}ms")
        try {
            return block()
        } finally {
            // After a failed statement the transaction is aborted and nothing more can run in it: the original error matters.
            runCatching { setLockTimeout(session, previous) }
        }
    }

    private fun setLockTimeout(session: Session, value: String) {
        session.doWork { c ->
            c.prepareStatement("select set_config('lock_timeout', ?, true)").use { it.setString(1, value); it.execute() }
        }
    }
}
