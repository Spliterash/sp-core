package ru.spliterash.core.gradle.roles

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.analysis.Artifact
import ru.spliterash.core.gradle.analysis.Fixtures
import ru.spliterash.core.gradle.analysis.ScopeLoader

class PolicyChecksTest {
    private fun artifact(vararg sources: String): Artifact =
        ScopeLoader.load(listOf("app" to Fixtures.compile(sources.toList()))).artifacts.single()

    private val stubs = """
        package org.springframework.security.access.prepost
        annotation class PreAuthorize(val value: String)
        annotation class PostAuthorize(val value: String)
    """.trimIndent()

    @Test
    fun `a security annotation on a method or a class names the class and the method`() {
        val found = PolicyChecks.forbiddenAnnotations(artifact(stubs, """
            package app
            import org.springframework.security.access.prepost.PreAuthorize
            import org.springframework.security.access.prepost.PostAuthorize
            class Controller { @PreAuthorize("hasAuthority('x')") fun delete() {} fun fine() {} }
            @PostAuthorize("true") class Whole
        """))
        assertEquals(2, found.size, found.toString())
        assertTrue(found.any { "class app.Controller, method delete: @PreAuthorize is forbidden" in it }, found.toString())
        assertTrue(found.any { "class app.Whole: @PostAuthorize is forbidden" in it }, found.toString())
    }

    @Test
    fun `a class without them passes`() {
        assertEquals(emptyList<String>(), PolicyChecks.forbiddenAnnotations(artifact("package app\nclass Clean { fun run() {} }")))
    }
}
