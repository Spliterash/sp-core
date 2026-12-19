package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import ru.spliterash.core.gradle.analysis.Fixtures.analyze
import ru.spliterash.core.gradle.analysis.Fixtures.errorsOf

class ThrowRulesTest {
    @Test
    fun `throw of a new concrete error is derived`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Mut { @MutationMapping fun buy(): Order { throw NoMoneyException() } }
        """)
        assertEquals(listOf("NoMoney"), result.errorsOf("buy"))
    }

    @Test
    fun `concrete static type adds its concrete subclasses`() {
        val (result, _) = analyze(ERRORS, """
            package app
            import ru.spliterash.core.annotations.DomainErrorException
            open class BaseDomainException : DomainErrorException("base")
            class ChildException : BaseDomainException()
            class Mut { @MutationMapping fun buy(e: BaseDomainException): Order { throw e } }
        """)
        assertEquals(listOf("BaseDomain", "Child"), result.errorsOf("buy"))
    }

    @Test
    fun `abstract static type fails the build with method, line and call chain`() {
        val e = assertThrows<SpCoreAnalysisException> {
            analyze(ERRORS, """
                package app
                import ru.spliterash.core.annotations.DomainErrorException
                class Errors { fun domain(message: String): DomainErrorException = NoMoneyException() }
                class Case(private val errors: Errors) { fun run(): Order { throw errors.domain("x") } }
                class Mut(private val case: Case) { @MutationMapping fun buy(): Order = case.run() }
            """)
        }
        val message = e.message!!
        assertTrue("app.Case.run" in message, message)
        assertTrue(Regex("Source1\\.kt:\\d+").containsMatchIn(message), message)
        assertTrue("ru.spliterash.core.annotations.DomainErrorException" in message, message)
        assertTrue("app.Mut.buy -> app.Case.run" in message, message)
    }

    @Test
    fun `abstract throw outside any entry point is not an error`() {
        val (result, _) = analyze(ERRORS, """
            package app
            import ru.spliterash.core.annotations.DomainErrorException
            class Unused { fun boom(e: DomainErrorException): Nothing = throw e }
            class Mut { @MutationMapping fun buy(): Order = Order() }
        """)
        assertEquals(emptyList<String>(), result.errorsOf("buy"))
    }

    @Test
    fun `opaque Throwable gives a warning and no errors`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Mut { @MutationMapping fun buy(e: Throwable): Order { throw e } }
        """)
        assertEquals(emptyList<String>(), result.errorsOf("buy"))
        assertEquals(1, result.warnings.size, result.warnings.toString())
        assertTrue("app.Mut.buy" in result.warnings.single() && "Source1.kt" in result.warnings.single(), result.warnings.single())
    }

    @Test
    fun `opaque RuntimeException and Exception from a parameter are warnings too`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Mut {
                @MutationMapping fun a(e: RuntimeException): Order { throw e }
                @MutationMapping fun b(e: Exception): Order { throw e }
            }
        """)
        assertEquals(2, result.warnings.size, result.warnings.toString())
    }

    @Test
    fun `errors of other types are ignored`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Mut { @MutationMapping fun buy(): Order { throw IllegalStateException("x") } }
        """)
        assertEquals(emptyList<String>(), result.errorsOf("buy"))
        assertEquals(emptyList<String>(), result.warnings)
    }

    @Test
    fun `a branch that throws one of two new errors keeps both`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Mut { @MutationMapping fun buy(flag: Boolean): Order { throw if (flag) NoMoneyException() else NotFoundException() } }
        """)
        assertEquals(listOf("NoMoney", "NotFound"), result.errorsOf("buy"))
    }
}
