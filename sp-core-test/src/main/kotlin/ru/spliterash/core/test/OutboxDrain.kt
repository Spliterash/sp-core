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
import java.time.Clock
import java.util.concurrent.CopyOnWriteArrayList
import javax.sql.DataSource

/**
 * Runs the outbox tasks that are due at the time of the test clock, in the calling thread. With
 * `sp-core.test.outbox-manual=true` the background scheduler is paused from the start, so a test sees exactly the runs
 * it asked for; otherwise it is paused at the first [runDue]. A failing task rethrows its exception from [runDue].
 */
class OutboxDrain(
    private val scheduler: Scheduler,
    private val dataSource: DataSource,
    private val tasks: List<Task<*>>,
    private val clock: Clock,
    private val overrides: ObjectProvider<DbSchedulerOverrides>,
) {
    /** Stops the background scheduler, so only [runDue] executes tasks. Called by the auto-configuration for `sp-core.test.outbox-manual=true`. */
    fun takeOver() = scheduler.pause()

    private val failures = CopyOnWriteArrayList<Throwable>()
    private val time = SettableClock()
    private val manual: ManualScheduler by lazy {
        takeOver()
        val builder = TestHelper.createManualScheduler(dataSource, tasks.map { Capturing(it as Task<Any>, failures) })
        overrides.ifAvailable?.serializer()?.ifPresent { builder.serializer(it) }
        builder.clock(time)
        builder.start()
    }

    /** Runs every task due now once. Rethrows the exception of the first failed task; the others are attached as suppressed. */
    fun runDue() {
        failures.clear()
        time.set(clock.instant())
        manual.runAnyDueExecutions()
        val failed = failures.toList()
        if (failed.isNotEmpty()) throw failed.first().also { first -> failed.drop(1).forEach(first::addSuppressed) }
    }
}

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
