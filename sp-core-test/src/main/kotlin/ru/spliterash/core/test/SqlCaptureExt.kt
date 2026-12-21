package ru.spliterash.core.test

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
