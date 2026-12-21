package ru.spliterash.core.test

import java.util.concurrent.CopyOnWriteArrayList

object SqlCapture {
    private val statements = CopyOnWriteArrayList<String>()

    @Volatile
    private var recording = false

    internal fun record(sql: String) {
        if (recording) statements += sql
    }

    /** Runs [block] and returns what it did and the statements it sent, in order. */
    fun <T> capture(block: () -> T): Pair<T, List<String>> {
        statements.clear()
        recording = true
        try {
            val result = block()
            return result to statements.toList()
        } finally {
            recording = false
        }
    }
}
