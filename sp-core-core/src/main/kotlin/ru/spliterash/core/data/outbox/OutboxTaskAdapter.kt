package ru.spliterash.core.data.outbox

import com.github.kagkarlsson.scheduler.task.ExecutionContext
import com.github.kagkarlsson.scheduler.task.TaskInstance
import com.github.kagkarlsson.scheduler.task.helper.OneTimeTask
import org.springframework.beans.factory.BeanFactory
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate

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
