@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Templates: the entities and the actions made from a declaration, and the declarations that fail the build. */
class TemplateModelTest {
    private val head = """
        package x
        import jakarta.persistence.*
        import ru.spliterash.core.annotations.*
        import ru.spliterash.core.data.entity.BaseEntity
        import ru.spliterash.core.templates.*
    """.trimIndent()

    private fun level(templated: Boolean = true, api: Boolean = true) = """
        @Entity
        ${if (api) "@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE], bulk = true)" else ""}
        ${if (templated) "@Templated" else ""}
        class Level : BaseEntity() {
            @Input var number: Int = 0
            ${if (templated) "@Embedded var templateLink = TemplateLink()" else ""}
        }
    """

    private fun template(name: String = "Repeat", generates: String = "Level::class", className: String = "RepeatDef") = """
        data class ${className}Params(val period: Int)
        data class ${className}Settings(val label: String = "")
        @Template(name = "$name", revision = 2, generates = [$generates])
        class $className : TemplateDefinition<${className}Params, ${className}Settings> {
            override fun defaultSettings() = ${className}Settings()
            override fun GraphBuilder.desiredGraph(params: ${className}Params, settings: ${className}Settings) {}
        }
    """

    private fun run(vararg parts: String) = runKsp(head + "\n" + parts.joinToString("\n"))

    private fun index(run: KspRun) = String(run.resources.entries.first { it.key.endsWith("test.json") }.value)

    @Test
    fun `a template gets the instance and the settings, the apply right and the actions of the generated type`() {
        val run = run(level(), template())
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val index = index(run)
        assertTrue("\"name\":\"RepeatTemplateInstance\"" in index, index)
        assertTrue("\"name\":\"RepeatTemplateSettings\"" in index, index)
        assertTrue("\"key\":\"RepeatTemplateInstance.actions.apply\"" in index, index)
        assertTrue("\"field\":\"revertLevelToTemplate\"" in index && "\"field\":\"unlinkLevelFromTemplate\"" in index && "\"field\":\"pushLevelOverrideToTemplate\"" in index, index)
        assertTrue("\"field\":\"bulkRevertLevelToTemplate\"" in index, index)
        assertTrue("\"name\":\"generated\"" in index || "generatedLevels" in index || "\"function\":\"generated\"" in index, index)
    }

    @Test
    fun `a generated type without Templated fails the build with the names of the template and the class`() {
        val run = run(level(templated = false), template())
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode)
        assertTrue("Repeat" in run.result.messages && "x.Level" in run.result.messages && "@Templated" in run.result.messages, run.result.messages)
    }

    @Test
    fun `a templated type needs Api`() {
        val run = run(level(api = false), template())
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode)
        assertTrue("x.Level" in run.result.messages && "@Api" in run.result.messages, run.result.messages)
    }

    @Test
    fun `two templates with one name fail the build`() {
        val run = run(level(), template(), template(className = "OtherDef"))
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode)
        assertTrue("Repeat" in run.result.messages, run.result.messages)
    }

    @Test
    fun `the generated sources are the entities of the template and the component of the type`() {
        val run = run(level(), template())
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val sources = run.generatedSources().keys
        assertTrue(sources.any { it.startsWith("RepeatDef") && it.endsWith("TemplateApi.kt") }, sources.toString())
        assertTrue(sources.any { it.startsWith("Level") && it.endsWith("Templated.kt") }, sources.toString())
        assertFalse(sources.any { it.contains("Gone") })
    }
}
