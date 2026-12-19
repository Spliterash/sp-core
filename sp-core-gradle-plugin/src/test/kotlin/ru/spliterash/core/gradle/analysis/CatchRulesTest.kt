package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.analysis.Fixtures.analyze
import ru.spliterash.core.gradle.analysis.Fixtures.errorsOf

class CatchRulesTest {
    private val case = """
        package app
        class Case {
            fun run(flag: Boolean) { if (flag) throw NoMoneyException() else throw NotFoundException() }
            fun cleanup() {}
        }
    """

    @Test
    fun `a caught error is excluded and the others stay`() {
        val (result, _) = analyze(ERRORS, case, """
            package app
            class Mut(private val c: Case) {
                @MutationMapping fun buy(flag: Boolean): Order = try { c.run(flag); Order() } catch (e: NoMoneyException) { Order() }
            }
        """)
        assertEquals(listOf("NotFound"), result.errorsOf("buy"))
    }

    @Test
    fun `catching a category or Throwable excludes what it covers`() {
        val (result, _) = analyze(ERRORS, case, """
            package app
            class Mut(private val c: Case) {
                @MutationMapping fun a(flag: Boolean): Order = try { c.run(flag); Order() } catch (e: DomainErrorException) { Order() }
                @MutationMapping fun b(flag: Boolean): Order = try { c.run(flag); Order() } catch (e: Throwable) { Order() }
                @MutationMapping fun c(flag: Boolean): Order = try { c.run(flag); Order() } catch (e: ApiException) { Order() }
            }
        """)
        assertEquals(listOf("NotFound"), result.errorsOf("a"))
        assertEquals(emptyList<String>(), result.errorsOf("b"))
        assertEquals(emptyList<String>(), result.errorsOf("c"))
    }

    @Test
    fun `rethrow of a caught category keeps the concrete types and does not fail the build`() {
        val (result, _) = analyze(ERRORS, case, """
            package app
            class Mut(private val c: Case) {
                @MutationMapping fun buy(flag: Boolean): Order {
                    try { c.run(flag) } catch (e: ApiException) { println(e); throw e }
                    return Order()
                }
            }
        """)
        assertEquals(listOf("NoMoney", "NotFound"), result.errorsOf("buy"))
    }

    @Test
    fun `rethrow of a narrow catch returns only what it could catch`() {
        val (result, _) = analyze(ERRORS, case, """
            package app
            class Mut(private val c: Case) {
                @MutationMapping fun buy(flag: Boolean): Order {
                    try { c.run(flag) } catch (e: DomainErrorException) { throw e }
                    return Order()
                }
            }
        """)
        assertEquals(listOf("NoMoney", "NotFound"), result.errorsOf("buy"))
    }

    @Test
    fun `an error thrown from a handler replaces the caught one`() {
        val (result, _) = analyze(ERRORS, case, """
            package app
            class Mut(private val c: Case) {
                @MutationMapping fun buy(flag: Boolean): Order {
                    try { c.run(flag) } catch (e: NoMoneyException) { throw VersionConflictException() }
                    return Order()
                }
            }
        """)
        assertEquals(listOf("NotFound", "VersionConflict"), result.errorsOf("buy"))
    }

    @Test
    fun `finally does not exclude errors`() {
        val (result, _) = analyze(ERRORS, case, """
            package app
            class Mut(private val c: Case) {
                @MutationMapping fun buy(flag: Boolean): Order {
                    try { c.run(flag) } finally { c.cleanup() }
                    return Order()
                }
            }
        """)
        assertEquals(listOf("NoMoney", "NotFound"), result.errorsOf("buy"))
    }

    @Test
    fun `finally inside a catching try keeps the catch semantics`() {
        val (result, _) = analyze(ERRORS, case, """
            package app
            class Mut(private val c: Case) {
                @MutationMapping fun buy(flag: Boolean): Order {
                    try { try { c.run(flag) } finally { c.cleanup() } } catch (e: NoMoneyException) { }
                    return Order()
                }
            }
        """)
        assertEquals(listOf("NotFound"), result.errorsOf("buy"))
    }

    @Test
    fun `runCatching excludes errors and getOrThrow warns`() {
        val (result, _) = analyze(ERRORS, case, """
            package app
            class Mut(private val c: Case) {
                @MutationMapping fun buy(flag: Boolean): Order = runCatching { c.run(flag); Order() }.getOrThrow()
            }
        """)
        assertEquals(emptyList<String>(), result.errorsOf("buy"))
        assertEquals(1, result.warnings.size, result.warnings.toString())
        assertTrue("app.Mut.buy" in result.warnings.single(), result.warnings.single())
    }

    @Test
    fun `suspend state machine does not produce rethrow warnings`() {
        val (result, _) = analyze(ERRORS, """
            package app
            suspend fun pause(): Int = kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn { 1 }
            class Mut { @MutationMapping suspend fun buy(): Order { pause(); pause(); return Order() } }
        """)
        assertEquals(emptyList<String>(), result.warnings)
    }
}
