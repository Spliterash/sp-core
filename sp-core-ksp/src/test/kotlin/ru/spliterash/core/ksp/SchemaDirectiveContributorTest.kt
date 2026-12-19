@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.google.devtools.ksp.processing.Resolver
import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SchemaDirectiveContributorTest {
    private val options = mapOf("spcore.module" to ":economy", "spcore.version" to "0.1.0")
    private val indexPath = "META-INF/sp-core/index/economy.json"

    private class Audit : SchemaDirectiveContributor {
        override fun contribute(resolver: Resolver, model: ModuleModel) = DirectiveContribution(
            listOf("directive @audit(level: Int!) on FIELD_DEFINITION"),
            model.entities.flatMap { e -> e.fields.filter { it.input }.map { DirectiveApplication(e.name + "." + it.name, "@audit(level: 2)") } },
        )
    }

    @Test
    fun `a contribution is written into the index, sorted`() {
        val run = runKsp("package x\n" + MODEL, options, listOf(Audit(), Audit()))
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val index = String(run.resources.getValue(indexPath))
        assertTrue("\"directives\"" in index, index)
        assertTrue("\"directive @audit(level: Int!) on FIELD_DEFINITION\"" in index, index)
        assertTrue("{\"target\":\"Account.balance\",\"directive\":\"@audit(level: 2)\"}" in index, index)
        assertEquals(1, Regex("directive @audit").findAll(index).count(), "duplicates are merged")
    }

    @Test
    fun `without a contributor the index has no directives`() {
        val run = runKsp("package x\n" + MODEL, options, emptyList())
        assertFalse("directives" in String(run.resources.getValue(indexPath)))
    }
}
