@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Ids inside JSON: found at any depth of a type that contains itself, and refused without `@EntityReference`. */
class JsonReferenceModelTest {
    private fun run(rule: String) = runKsp(
        """
        package x
        import jakarta.persistence.Entity
        import org.hibernate.annotations.JdbcTypeCode
        import org.hibernate.type.SqlTypes
        import ru.spliterash.core.annotations.*
        import ru.spliterash.core.data.entity.BaseEntity
        import java.util.UUID

        sealed interface Rule
        @ApiName("all") data class AllRule(val of: List<Rule>) : Rule
        @ApiName("not") data class NotRule(val rule: Rule) : Rule
        $rule

        @Entity
        @Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
        class Item : BaseEntity() {
            @Input lateinit var title: String
            @Input @JdbcTypeCode(SqlTypes.JSON) var rule: Rule? = null
            @Input @JdbcTypeCode(SqlTypes.JSON) var rules: List<Rule> = emptyList()
        }
        """.trimIndent(),
    )

    @Test
    fun `the id is collected and searched for at any depth`() {
        val run = run("@ApiName(\"owns\") data class OwnsRule(@EntityReference(Item::class) val itemId: UUID) : Rule")
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val index = String(run.resources.getValue("META-INF/sp-core/index/test.json"))
        val filter = """ ? (@.\"@type\" == \"owns\").itemId"""
        assertTrue("$.**$filter" in index && "$[*].**$filter" in index, index)
        val collect = run.generatedSources().values.single { "object ItemReferences" in it }
        assertTrue("private fun tree0(node: x.Rule" in collect, collect)
    }

    @Test
    fun `an id a client writes without the annotation fails the compilation`() {
        val run = run("@ApiName(\"owns\") data class OwnsRule(val itemId: UUID) : Rule")
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode, run.result.messages)
        assertTrue("x.OwnsRule.itemId" in run.result.messages && "@EntityReference" in run.result.messages, run.result.messages)
    }
}
