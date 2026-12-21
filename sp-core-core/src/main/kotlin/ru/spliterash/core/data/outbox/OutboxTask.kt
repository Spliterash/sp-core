package ru.spliterash.core.data.outbox

/**
 * Work that must happen after a commit and be repeated until it succeeds. Declare it as a Spring bean; it is registered
 * with the scheduler automatically. Queue it with [Outbox.afterCommit] from a domain case.
 */
interface OutboxTask<T : Any> {
    /** Unique name of the task type, stored in `scheduled_tasks.task_name`. */
    val name: String

    /** Type of the task data; it is stored as JSON. */
    val dataType: Class<T>

    /** `true`: [execute] runs in its own transaction. `false`: the task manages transactions itself (HTTP calls to providers). */
    val transactional: Boolean get() = true

    val retry: RetryPolicy get() = RetryPolicy.DEFAULT

    fun execute(data: T)
}
