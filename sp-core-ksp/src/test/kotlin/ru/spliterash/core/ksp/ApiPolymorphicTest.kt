@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** An `@ApiPolymorphic` interface collects its `@ApiVariant` classes from any package of the module. */
class ApiPolymorphicTest {
    private val root = """
        package a
        import ru.spliterash.core.annotations.ApiPolymorphic

        @ApiPolymorphic
        interface PayMethod
    """.trimIndent()

    private fun variants(vararg lines: String) = "package b\nimport ru.spliterash.core.annotations.ApiVariant\n\n" + lines.joinToString("\n")

    private val action = """
        package x
        import ru.spliterash.core.annotations.Action
        import ru.spliterash.core.annotations.GlobalActions

        data class Payment(val method: a.PayMethod, val amount: Int)

        class PaymentActions : GlobalActions {
            @Action
            fun pay(payment: Payment): Int = payment.amount
        }
    """.trimIndent()

    private fun run(vararg variantLines: String) = runKsp(action, moreSources = listOf(root, variants(*variantLines)))

    @Test
    fun `variants of another package make a oneOf input that decodes by their keys`() {
        val run = run(
            "@ApiVariant(\"card\") data class Card(val number: String) : a.PayMethod",
            "@ApiVariant(\"cash\") data class Cash(val change: Int) : a.PayMethod",
        )
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val index = String(run.resources.getValue("META-INF/sp-core/index/test.json"))
        assertTrue("\"poly\":true" in index.replace(" ", "") && "\"key\":\"card\"" in index.replace(" ", "") && "\"key\":\"cash\"" in index.replace(" ", ""), index)
        val decoder = run.generatedSources().values.single { "\"card\" ->" in it && "\"cash\" ->" in it }
        assertTrue("exactly one of card, cash must be set" in decoder, decoder)
    }

    @Test
    fun `an interface without variants fails the compilation`() {
        val run = run("class Unrelated")
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode, run.result.messages)
        assertTrue("a.PayMethod" in run.result.messages && "@ApiVariant" in run.result.messages, run.result.messages)
    }

    @Test
    fun `a blank key fails the compilation`() {
        val run = run("@ApiVariant(\" \") data class Card(val number: String) : a.PayMethod")
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode, run.result.messages)
        assertTrue("b.Card" in run.result.messages, run.result.messages)
    }

    @Test
    fun `two variants with one key fail the compilation`() {
        val run = run(
            "@ApiVariant(\"card\") data class Card(val number: String) : a.PayMethod",
            "@ApiVariant(\"card\") data class Cash(val change: Int) : a.PayMethod",
        )
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode, run.result.messages)
        assertTrue("card" in run.result.messages, run.result.messages)
    }
}
