package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import ru.spliterash.core.gradle.analysis.Fixtures.analyze
import java.io.File

class ErrorNamingTest {
    private val rows = File(System.getProperty("spcore.errorNamesCsv")).readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split(",") }

    @Test
    fun `same pairs as sp-core-annotations`() {
        assertTrue(rows.size >= 5)
        for ((className, type, code) in rows) {
            val internal = className.replace('.', '/')
            assertEquals(type, ErrorNaming.typeName(internal), "type of $className")
            assertEquals(code, ErrorNaming.code(type), "code of $className")
        }
    }

    @Test
    fun `two classes with one type name fail with both class names`() {
        val (result, scope) = analyze("""
            package app
            class Order
            class Mut {
                @MutationMapping fun a(): Order { throw a.NoMoneyException() }
                @MutationMapping fun b(): Order { throw b.NoMoney() }
            }
        """, "package a\nclass NoMoneyException : ru.spliterash.core.annotations.DomainErrorException(\"a\")", "package b\nclass NoMoney : ru.spliterash.core.annotations.DomainErrorException(\"b\")")
        val e = assertThrows<SpCoreAnalysisException> { ErrorRegistry.build(result.operations, scope.index) }
        assertTrue("a.NoMoneyException" in e.message!! && "b.NoMoney" in e.message!! && "'NoMoney'" in e.message!!, e.message)
    }

    @Test
    fun `category follows the base class`() {
        val (result, scope) = analyze("""
            package app
            class Order
            class NoMoneyException : ru.spliterash.core.annotations.DomainErrorException("x")
            class NotFoundException : ru.spliterash.core.annotations.CommonErrorException("y")
            class Mut { @MutationMapping fun a(f: Boolean): Order { if (f) throw NoMoneyException() else throw NotFoundException() } }
        """)
        val errors = ErrorRegistry.build(result.operations, scope.index)
        assertEquals(mapOf("NoMoney" to ErrorCategory.DOMAIN, "NotFound" to ErrorCategory.COMMON), errors.values.associate { it.type to it.category })
        assertEquals("NO_MONEY", errors.values.first { it.type == "NoMoney" }.code)
    }
}
