package ru.spliterash.core.test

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
