package ru.spliterash.core.data.concurrency

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Runs the tasks at the same time on separate threads and returns their futures in order. */
fun <T> inParallel(vararg tasks: () -> T): List<Future<T>> {
    val pool = Executors.newFixedThreadPool(tasks.size)
    try {
        return tasks.map { task -> pool.submit(Callable { task() }) }.also { futures -> futures.forEach { runCatching { it.get() } } }
    } finally {
        pool.shutdown()
    }
}
