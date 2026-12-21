package ru.spliterash.core.test

import com.github.kagkarlsson.scheduler.task.CompletionHandler
import com.github.kagkarlsson.scheduler.task.ExecutionContext
import com.github.kagkarlsson.scheduler.task.TaskInstance
import com.github.kagkarlsson.scheduler.task.Task

/** The scheduler swallows the exception of a task after handing it to the failure handler; this keeps it for the test. */
internal class Capturing(private val inner: Task<Any>, private val failures: MutableList<Throwable>) : Task<Any> by inner {
    override fun execute(taskInstance: TaskInstance<Any>, executionContext: ExecutionContext): CompletionHandler<Any> =
        try {
            inner.execute(taskInstance, executionContext)
        } catch (t: Throwable) {
            failures += t
            throw t
        }
}
