package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.analysis.Fixtures.analyze
import ru.spliterash.core.gradle.analysis.Fixtures.errorsOf

class RecursionTest {
    @Test
    fun `mutual recursion terminates and keeps the error of the inner method`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class CycleDetectedException : DomainErrorException("cycle")
            class Walker {
                fun a(n: Int): Int = if (n > 0) b(n - 1) else 0
                fun b(n: Int): Int { if (n == 5) throw CycleDetectedException(); return a(n) }
            }
            class Mut(private val w: Walker) { @MutationMapping fun walk(): Order { w.a(10); return Order() } }
        """)
        assertEquals(listOf("CycleDetected"), result.errorsOf("walk"))
    }

    @Test
    fun `self recursion and a three-way cycle terminate`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Walker {
                fun self(n: Int): Int = if (n > 0) self(n - 1) else throw NotFoundException()
                fun x(n: Int): Int = y(n)
                fun y(n: Int): Int = z(n)
                fun z(n: Int): Int = if (n > 0) x(n - 1) else throw NoMoneyException()
            }
            class Mut(private val w: Walker) {
                @MutationMapping fun s(): Order { w.self(3); return Order() }
                @MutationMapping fun t(): Order { w.x(3); return Order() }
            }
        """)
        assertEquals(listOf("NotFound"), result.errorsOf("s"))
        assertEquals(listOf("NoMoney"), result.errorsOf("t"))
    }

    @Test
    fun `a catch inside a cycle is applied to the fixed point`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Walker {
                fun a(n: Int): Int = try { b(n) } catch (e: NoMoneyException) { 0 }
                fun b(n: Int): Int { if (n == 0) throw NoMoneyException(); if (n == 1) throw NotFoundException(); return a(n - 1) }
            }
            class Mut(private val w: Walker) { @MutationMapping fun walk(): Order { w.a(3); return Order() } }
        """)
        assertEquals(listOf("NotFound"), result.errorsOf("walk"))
    }
}
