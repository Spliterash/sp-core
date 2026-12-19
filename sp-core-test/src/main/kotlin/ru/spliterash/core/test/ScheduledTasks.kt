package ru.spliterash.core.test

import com.github.kagkarlsson.scheduler.Scheduler
import com.github.kagkarlsson.scheduler.boot.config.DbSchedulerOverrides
import com.github.kagkarlsson.scheduler.task.CompletionHandler
import com.github.kagkarlsson.scheduler.task.ExecutionContext
import com.github.kagkarlsson.scheduler.task.TaskInstance
import com.github.kagkarlsson.scheduler.task.Task
import com.github.kagkarlsson.scheduler.testhelper.ManualScheduler
import com.github.kagkarlsson.scheduler.testhelper.SettableClock
import com.github.kagkarlsson.scheduler.testhelper.TestHelper
import org.springframework.beans.factory.ObjectProvider
import java.sql.Timestamp
import java.time.Clock
import java.util.concurrent.CopyOnWriteArrayList
import javax.sql.DataSource

/**
 * Runs the scheduled tasks (outbox, state timers, scheduled operations) that are due at the time of the test clock, in the
 * calling thread. The background scheduler is paused (`sp-core.test.outbox-manual=true`, set by `@SpCoreTest`), so a test sees
 * exactly the runs it asked for. A failing task rethrows its exception from [runDue].
 */
public class ScheduledTasks(
    private val scheduler: Scheduler,
    private val dataSource: DataSource,
    private val tasks: List<Task<*>>,
    private val clock: Clock,
    private val overrides: ObjectProvider<DbSchedulerOverrides>,
) {
    /** Stops the background scheduler, so only [runDue] executes tasks. Called by the auto-configuration. */
    public fun takeOver(): Unit = scheduler.pause()

    private val failures = CopyOnWriteArrayList<Throwable>()
    private val time = SettableClock()
    private val manual: ManualScheduler by lazy {
        takeOver()
        val builder = TestHelper.createManualScheduler(dataSource, tasks.map { Capturing(it as Task<Any>, failures) })
        overrides.ifAvailable?.serializer()?.ifPresent { builder.serializer(it) }
        builder.clock(time)
        builder.start()
    }

    /**
     * Runs every task due now, then the tasks they queued, until nothing is due. Rethrows the exception of the first failed
     * task (the others are suppressed on it). More than [maxIterations] rounds fail the test with the names of the tasks
     * that are still due: a chain that never ends.
     */
    public fun runDue(maxIterations: Int = 100) {
        failures.clear()
        time.set(clock.instant())
        var round = 0
        while (true) {
            val due = dueTasks()
            if (due.isEmpty()) break
            if (++round > maxIterations) {
                throw AssertionError("Scheduled tasks are still due after $maxIterations rounds: ${due.distinct().joinToString()}")
            }
            manual.runAnyDueExecutions()
            val failed = failures.toList()
            if (failed.isNotEmpty()) throw failed.first().also { first -> failed.drop(1).forEach(first::addSuppressed) }
        }
    }

    /** The names of the tasks that are due now and not running (one entry per execution). */
    public fun dueTasks(): List<String> = dataSource.connection.use { c ->
        c.prepareStatement("select task_name from scheduled_tasks where execution_time <= ? and not picked order by execution_time").use { s ->
            s.setTimestamp(1, Timestamp.from(clock.instant()))
            s.executeQuery().use { rs -> generateSequence { if (rs.next()) rs.getString(1) else null }.toList() }
        }
    }
}

/** Former name of [ScheduledTasks]. */
@Deprecated("Renamed", ReplaceWith("ScheduledTasks"))
public typealias OutboxDrain = ScheduledTasks

/** The scheduler swallows the exception of a task after handing it to the failure handler; this keeps it for the test. */
private class Capturing(private val inner: Task<Any>, private val failures: MutableList<Throwable>) : Task<Any> by inner {
    override fun execute(taskInstance: TaskInstance<Any>, executionContext: ExecutionContext): CompletionHandler<Any> =
        try {
            inner.execute(taskInstance, executionContext)
        } catch (t: Throwable) {
            failures += t
            throw t
        }
}
