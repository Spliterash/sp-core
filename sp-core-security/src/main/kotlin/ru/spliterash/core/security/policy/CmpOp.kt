package ru.spliterash.core.security.policy

enum class CmpOp(val symbol: String) {
    EQ("=="), NE("!="), LT("<"), LE("<="), GT(">"), GE(">=");

    companion object {
        fun of(symbol: String): CmpOp = entries.first { it.symbol == symbol }
    }
}
