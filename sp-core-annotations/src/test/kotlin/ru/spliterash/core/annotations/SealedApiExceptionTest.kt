@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.annotations

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SealedApiExceptionTest {
    private fun compile(source: String) = KotlinCompilation().apply {
        sources = listOf(SourceFile.kotlin("Foo.kt", source))
        inheritClassPath = true
        verbose = false
    }.compile()

    @Test
    fun `direct subclass of ApiException does not compile`() {
        val result = compile("""
            import ru.spliterash.core.annotations.ApiException
            class Foo : ApiException("x")
        """.trimIndent())
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue(result.messages.contains("sealed", ignoreCase = true), result.messages)
    }

    @Test
    fun `subclass of a category compiles`() {
        val result = compile("""
            import ru.spliterash.core.annotations.DomainErrorException
            class NoMoneyException : DomainErrorException("x")
        """.trimIndent())
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
    }
}
