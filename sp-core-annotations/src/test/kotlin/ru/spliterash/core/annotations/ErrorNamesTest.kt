package ru.spliterash.core.annotations

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

class ErrorNamesTest {
    private val rows = File("src/test/resources/error-names.csv").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { it.split(",") }

    @Test
    fun `every pair of the shared table matches`() {
        assertEquals(true, rows.isNotEmpty())
        for ((className, type, code) in rows) {
            assertEquals(type, ErrorNames.typeName(className), "type of $className")
            assertEquals(code, ErrorNames.code(type), "code of $className")
        }
    }

    class NoMoneyException : DomainErrorException("Недостаточно средств")

    @Test
    fun `code of an instance is derived from its class`() {
        val e = NoMoneyException()
        assertEquals("NO_MONEY", e.code)
        assertEquals("Недостаточно средств", e.message)
    }
}
