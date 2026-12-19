package ru.spliterash.core.data.outbox

import com.github.kagkarlsson.scheduler.task.ExecutionComplete
import com.github.kagkarlsson.scheduler.task.ExecutionContext
import com.github.kagkarlsson.scheduler.task.ExecutionOperations
import com.github.kagkarlsson.scheduler.task.FailureHandler
import com.github.kagkarlsson.scheduler.task.TaskInstance
import com.github.kagkarlsson.scheduler.task.helper.OneTimeTask
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.BeanFactory
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/** Failure handler: waits as the task's [RetryPolicy] says, never deletes the task, logs and counts every failure. */
internal class OutboxFailureHandler(
    private val taskName: String,
    private val policy: () -> RetryPolicy,
    private val clock: Clock,
    private val meters: () -> MeterRegistry?,
) : FailureHandler<Any> {
    override fun onFailure(complete: ExecutionComplete, operations: ExecutionOperations<Any>) {
        val previous = complete.execution.consecutiveFailures
        val delay = policy().delayAfter(previous)
        log.warn("Outbox task {}:{} failed {} time(s) in a row, retry in {}", taskName, complete.execution.taskInstance.id, previous + 1, delay, complete.cause.orElse(null))
        meters()?.counter(FAILURES_METRIC, "task", taskName)?.increment()
        operations.reschedule(complete, clock.instant().plus(delay))
    }

    companion object {
        const val FAILURES_METRIC = "sp_core_outbox_failures"
        private val log = LoggerFactory.getLogger(OutboxFailureHandler::class.java)
    }
}

/** The scheduler's view of an [OutboxTask]; the bean itself is looked up at execution time, so tasks may use [Outbox]. */
internal class OutboxTaskAdapter(
    private val beanName: String,
    private val beans: BeanFactory,
    private val transactions: PlatformTransactionManager,
    name: String,
    dataType: Class<Any>,
    handler: OutboxFailureHandler,
) : OneTimeTask<Any>(name, dataType, handler) {
    override fun executeOnce(taskInstance: TaskInstance<Any>, executionContext: ExecutionContext) {
        @Suppress("UNCHECKED_CAST")
        val task = beans.getBean(beanName) as OutboxTask<Any>
        if (task.transactional) {
            TransactionTemplate(transactions).executeWithoutResult { task.execute(taskInstance.data) }
        } else {
            task.execute(taskInstance.data)
        }
    }
}
