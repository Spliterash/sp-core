package ru.spliterash.core.test

import org.hibernate.resource.jdbc.spi.StatementInspector
import java.util.concurrent.CopyOnWriteArrayList

/** Collects every SQL statement Hibernate sends while a test runs; installed by the test auto-configuration. */
class SqlCaptureInspector : StatementInspector {
    override fun inspect(sql: String): String = sql.also { SqlCapture.record(it) }
}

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

/** The statements of a measured block: [reads] are `select`s (also `with`), [writes] `insert`/`update`/`delete`/`merge`. */
data class SqlMeasure<T>(val result: T, val statements: List<String>) {
    val reads: Int get() = statements.count { kind(it) == Kind.READ }
    val writes: Int get() = statements.count { kind(it) == Kind.WRITE }

    private enum class Kind { READ, WRITE, OTHER }

    private fun kind(sql: String): Kind = when (sql.trimStart().substringBefore(' ').lowercase()) {
        "select", "with" -> Kind.READ
        "insert", "update", "delete", "merge" -> Kind.WRITE
        else -> Kind.OTHER
    }
}

/** Runs [block] and returns its result with the SQL it sent, split into reads and writes. */
fun <T> measureSql(block: () -> T): SqlMeasure<T> = SqlCapture.capture(block).let { (result, statements) -> SqlMeasure(result, statements) }

/**
 * Runs [block] and fails unless it sent exactly [expected] SQL statements: the contract of a loading plan, so that an N+1
 * is a red test and not a slow page.
 */
fun <T> assertSql(expected: Int, block: () -> T): T {
    val (result, statements) = SqlCapture.capture(block)
    check(statements.size == expected) {
        "Expected $expected SQL statements but ${statements.size} were sent:\n" + statements.mapIndexed { i, s -> "  ${i + 1}. $s" }.joinToString("\n")
    }
    return result
}
