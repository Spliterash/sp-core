package ru.spliterash.core.data.outbox

import com.github.kagkarlsson.scheduler.Scheduler
import com.github.kagkarlsson.scheduler.task.TaskInstance
import org.springframework.jdbc.datasource.DataSourceUtils
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Clock
import java.sql.SQLException
import java.time.Duration
import javax.sql.DataSource

/** Queues [OutboxTask]s in the transaction of the caller: a rollback cancels them, a commit wakes the executor. */
class Outbox(private val scheduler: Scheduler, private val dataSource: DataSource, private val clock: Clock) {
    private companion object {
        const val UNIQUE_VIOLATION = "23505"
    }

    /**
     * Queues [task] to run after the current transaction commits. [key] is unique within the task type: queueing the same
     * key again while the task has not finished creates nothing. Returns `true` when this call created the task.
     * Outside a transaction or in a read-only one it throws `IllegalTransactionStateException`.
     */
    fun <T : Any> afterCommit(task: OutboxTask<T>, key: String, delay: Duration = Duration.ZERO, data: () -> T): Boolean {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw IllegalTransactionStateException("Outbox task '${task.name}' must be queued in a read-write transaction")
        }
        val instance = TaskInstance(task.name, key, data())
        val created = insertAtSavepoint(instance, delay)
        if (created) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                // The row is invisible to the executor before the commit, so waking it earlier would be pointless.
                override fun afterCommit() = scheduler.triggerCheckForDueExecutions()
            })
        }
        return created
    }

    /**
     * A duplicate key makes PostgreSQL abort the whole transaction, and db-scheduler's own "already exists?" re-check then
     * fails too. The savepoint confines the abort to the insert.
     */
    private fun <T> insertAtSavepoint(instance: TaskInstance<T>, delay: Duration): Boolean {
        val connection = DataSourceUtils.getConnection(dataSource)
        val savepoint = connection.setSavepoint()
        try {
            return scheduler.scheduleIfNotExists(instance, clock.instant().plus(delay)).also { connection.releaseSavepoint(savepoint) }
        } catch (e: RuntimeException) {
            connection.rollback(savepoint)
            // The key already exists, even if its task has run and been deleted since.
            if (generateSequence<Throwable>(e) { it.cause }.any { it is SQLException && it.sqlState == UNIQUE_VIOLATION }) return false
            throw e
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource)
        }
    }
}
