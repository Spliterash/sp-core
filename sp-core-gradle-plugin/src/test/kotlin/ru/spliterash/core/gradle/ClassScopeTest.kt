package ru.spliterash.core.gradle

import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.analysis.Fixtures
import ru.spliterash.core.gradle.analysis.ScopeLoader
import java.lang.reflect.Proxy

class ClassScopeTest {
    private fun module(group: String): ComponentIdentifier = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(ModuleComponentIdentifier::class.java),
    ) { _, method, _ -> if (method.name == "getGroup") group else null } as ComponentIdentifier

    private fun project(): ComponentIdentifier = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(ProjectComponentIdentifier::class.java),
    ) { _, _, _ -> null } as ComponentIdentifier

    @Test
    fun `sp-core artifacts and projects are in scope, third-party jars are not`() {
        assertTrue(ScopeFilter.accepts(module("io.github.spliterash.spcore")))
        assertTrue(ScopeFilter.accepts(project()))
        assertFalse(ScopeFilter.accepts(module("org.springframework")))
        assertFalse(ScopeFilter.accepts(module("io.github.spliterash.other")))
    }

    @Test
    fun `classes are read from directories and from jars`() {
        val dir = Fixtures.compile(listOf("package app\nclass InDir"))
        val jarSource = Fixtures.compile(listOf("package app\nclass InJar"))
        val scope = ScopeLoader.load(listOf("dir" to dir, "jar" to Fixtures.jar(jarSource)))
        assertTrue("app/InDir" in scope.index.byName)
        assertTrue("app/InJar" in scope.index.byName)
        assertEquals(listOf("dir", "jar"), scope.artifacts.map { it.name })
    }
}
