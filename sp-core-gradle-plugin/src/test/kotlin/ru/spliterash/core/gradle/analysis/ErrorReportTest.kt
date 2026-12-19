package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.analysis.Fixtures.analyze

class ErrorReportTest {
    private val infos = errorInfos("app/NoMoneyException")

    @Test
    fun `the report gives the call chain to the throw for every error`() {
        val (result, _) = analyze(ERRORS + """
            class Wallet { fun charge() { throw NoMoneyException() } }
            class Service(private val w: Wallet) { fun pay() { w.charge() } }
            class Mut(private val s: Service) { @MutationMapping fun buy(): Order { s.pay(); return Order() } }
        """)
        val report = ErrorReport.render(result, infos)
        assertTrue(report.startsWith("mutation buy: NoMoney\n"), report)
        assertTrue("  NoMoney (app.NoMoneyException)\n    app.Mut.buy -> app.Service.pay -> app.Wallet.charge (Source0.kt:" in report, report)
    }

    @Test
    fun `a call with many possible targets is reported`() {
        val impls = (1..10).joinToString("; ") { "class H$it : Handler { override fun run() { ${if (it == 1) "throw NoMoneyException()" else ""} } }" }
        val (result, _) = analyze(ERRORS + """
            interface Handler { fun run() }
            $impls
            class Mut(private val h: Handler) { @MutationMapping fun buy(): Order { h.run(); return Order() } }
        """)
        assertEquals(1, result.wideCalls.size, result.wideCalls.toString())
        assertTrue("a call to run has 10 possible targets" in result.wideCalls.single(), result.wideCalls.single())
        assertTrue("wide calls" in ErrorReport.render(result, infos))
    }

    @Test
    fun `a narrow call is not reported`() {
        val (result, _) = analyze(ERRORS + """
            interface Handler { fun run() }
            class A : Handler { override fun run() { throw NoMoneyException() } }
            class B : Handler { override fun run() {} }
            class Mut(private val h: Handler) { @MutationMapping fun buy(): Order { h.run(); return Order() } }
        """)
        assertEquals(emptyList<String>(), result.wideCalls)
    }
}
