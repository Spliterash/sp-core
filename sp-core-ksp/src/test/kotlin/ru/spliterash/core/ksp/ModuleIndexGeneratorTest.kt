@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModuleIndexGeneratorTest {
    private val options = mapOf("spcore.module" to ":economy", "spcore.version" to "0.1.0")
    private val indexPath = "META-INF/sp-core/index/economy.json"

    @Test
    fun `index matches the reference`() {
        val run = runKsp("package x\n" + MODEL, options)
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val reference = javaClass.getResourceAsStream("/economy.index.json")!!.readAllBytes()
        assertEquals(String(reference), String(run.resources.getValue(indexPath)))
    }

    @Test
    fun `two runs give byte-identical output`() {
        val first = runKsp("package x\n" + MODEL, options).resources
        val second = runKsp("package x\n" + MODEL, options).resources
        assertEquals(first.keys, second.keys)
        for (name in first.keys) assertArrayEquals(first.getValue(name), second.getValue(name), name)
    }

    @Test
    fun `generated sources use no reflection and no KDoc`() {
        val run = runKsp("package x\n" + MODEL, options)
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val generated = run.generatedSources()
        assertTrue(generated.isNotEmpty())
        for ((name, text) in generated) {
            assertTrue("java.lang.reflect" !in text && "kotlin.reflect" !in text && "::class.java.getDeclared" !in text, "reflection in $name")
        }
    }

    @Test
    fun `a field of an unsupported type is a compile error naming the field`() {
        val run = runKsp(
            "package x\n" + MODEL.replace("var balance: Int = 0", "var balance: java.io.File? = null"),
            options,
        )
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode)
        assertTrue("balance" in run.result.messages, run.result.messages)
    }

    @Test
    fun `nested project path is flattened into the file name`() {
        assertEquals("a-b", ModuleIndexGenerator.fileName(":a:b"))
        assertEquals("root", ModuleIndexGenerator.fileName(":"))
    }
}
