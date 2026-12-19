package ru.spliterash.core.gradle.functional

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.SpCoreVersion

class MissingIndexFunctionalTest {
    @Test
    fun `a module that uses sp-core annotations without the plugin fails the assembly`() {
        val project = TestProject().settings("x").file("build.gradle.kts", """
            plugins { id("io.github.spliterash.spcore.application") }
            dependencies { implementation(project(":x")) }
        """).file("x/build.gradle.kts", """
            plugins { id("org.jetbrains.kotlin.jvm") }
            java { targetCompatibility = JavaVersion.VERSION_21 }
            kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }
            dependencies { implementation("io.github.spliterash.spcore:sp-core-annotations:${SpCoreVersion.VALUE}") }
        """).file("x/src/main/kotlin/x/Actions.kt", """
            package x
            import ru.spliterash.core.annotations.Action
            class Actions { @Action fun zeroing() {} }
        """).file("src/main/resources/graphql/schema.graphqls", "type Query { _empty: Boolean }")
        val result = project.buildAndFail("spCoreAssembleSchema")
        assertTrue(":x" in result.output && "io.github.spliterash.spcore" in result.output && "no sp-core index" in result.output, result.output)
    }
}
