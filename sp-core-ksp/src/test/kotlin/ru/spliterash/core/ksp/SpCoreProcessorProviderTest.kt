@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SpCoreProcessorProviderTest {
    @Test
    fun `empty source compiles and still writes an index`() {
        val run = runKsp("class Empty")
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        assertEquals(listOf("META-INF/sp-core/index/test.json"), run.resources.keys.toList())
    }

    @Test
    fun `missing spcore module option is a KSP error naming the option`() {
        val run = runKsp("class Empty", options = mapOf("spcore.version" to "0.1.0"))
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode)
        assertTrue("spcore.module" in run.result.messages, run.result.messages)
    }

    @Test
    fun `missing spcore version option is a KSP error naming the option`() {
        val run = runKsp("class Empty", options = mapOf("spcore.module" to ":x"))
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode)
        assertTrue("spcore.version" in run.result.messages, run.result.messages)
    }
}
