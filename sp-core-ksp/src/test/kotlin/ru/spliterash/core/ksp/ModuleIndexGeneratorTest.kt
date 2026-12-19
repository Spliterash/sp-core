@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ModuleIndexGeneratorTest {
    private val source = """
        package x

        import ru.spliterash.core.annotations.Action
        import ru.spliterash.core.annotations.Api
        import ru.spliterash.core.annotations.Searchable

        @Api
        class Account(@Searchable val mail: String)

        class BalanceActions {
            @Action
            fun zeroing() {}

            @Action("charge")
            fun addMoney() {}
        }

        @Action
        fun topLevel() {}
    """.trimIndent()

    private val expected = "{\"format\":1,\"spCoreVersion\":\"0.1.0\",\"module\":\":economy\",\"declarations\":[" +
        "{\"kind\":\"CLASS\",\"annotation\":\"ru.spliterash.core.annotations.Api\",\"owner\":\"x\",\"name\":\"Account\"}," +
        "{\"kind\":\"FUNCTION\",\"annotation\":\"ru.spliterash.core.annotations.Action\",\"owner\":\"x\",\"name\":\"topLevel\"}," +
        "{\"kind\":\"PROPERTY\",\"annotation\":\"ru.spliterash.core.annotations.Searchable\",\"owner\":\"x.Account\",\"name\":\"mail\"}," +
        "{\"kind\":\"FUNCTION\",\"annotation\":\"ru.spliterash.core.annotations.Action\",\"owner\":\"x.BalanceActions\",\"name\":\"addMoney\"}," +
        "{\"kind\":\"FUNCTION\",\"annotation\":\"ru.spliterash.core.annotations.Action\",\"owner\":\"x.BalanceActions\",\"name\":\"zeroing\"}" +
        "]}\n"

    private val options = mapOf("spcore.module" to ":economy", "spcore.version" to "0.1.0")

    @Test
    fun `index matches the reference`() {
        val run = runKsp(source, options)
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        assertEquals(expected, String(run.resources.getValue("META-INF/sp-core/index/economy.json")))
    }

    @Test
    fun `two runs give byte-identical output`() {
        val first = runKsp(source, options).resources.getValue("META-INF/sp-core/index/economy.json")
        val second = runKsp(source, options).resources.getValue("META-INF/sp-core/index/economy.json")
        assertArrayEquals(first, second)
    }

    @Test
    fun `nested project path is flattened into the file name`() {
        assertEquals("a-b", ModuleIndexGenerator.fileName(":a:b"))
        assertEquals("root", ModuleIndexGenerator.fileName(":"))
    }
}
