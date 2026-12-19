package ru.spliterash.core.gradle.functional

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import ru.spliterash.core.gradle.SpCoreVersion
import java.io.File
import java.util.Properties

class ModulePluginFunctionalTest {
    @Test
    fun `plugin version is the version of gradle properties`() {
        val shared = Properties().apply { File(System.getProperty("spcore.sharedProperties")).inputStream().use(::load) }
        assertEquals(shared.getProperty("version"), SpCoreVersion.VALUE)
    }

    private fun entityProject() = TestProject().settings().file("build.gradle.kts", """
        plugins { id("io.github.spliterash.spcore") }
        dependencies { compileOnly("jakarta.persistence:jakarta.persistence-api:3.2.0") }
    """).file("src/main/kotlin/x/Foo.kt", """
        package x
        import jakarta.persistence.Entity
        import jakarta.persistence.Id
        @Entity
        class Foo {
            @Id var id: Long = 0
            var name: String = ""
        }
    """)

    @Test
    fun `ksp configuration holds the processor of the plugin version`() {
        val result = entityProject().build("dependencies", "--configuration", "ksp")
        assertTrue("io.github.spliterash.spcore:sp-core-ksp:${SpCoreVersion.VALUE}" in result.output, result.output)
    }

    @Test
    fun `entity is not final, bytecode is Java 21 and the processor wrote the index`() {
        val project = entityProject()
        project.build("compileKotlin")
        val node = ClassNode().also { ClassReader(File(project.dir, "build/classes/kotlin/main/x/Foo.class").readBytes()).accept(it, 0) }
        assertEquals(65, node.version and 0xFFFF)
        assertEquals(0, node.access and Opcodes.ACC_FINAL, "class Foo must be open")
        for (m in node.methods.filter { it.name == "getName" || it.name == "setName" }) assertEquals(0, m.access and Opcodes.ACC_FINAL, m.name)
        val index = File(project.dir, "build/generated/ksp/main/resources/META-INF/sp-core/index/root.json")
        assertTrue(index.isFile, "index is missing")
        assertTrue("\"spCoreVersion\":\"${SpCoreVersion.VALUE}\"" in index.readText() && "\"module\":\":\"" in index.readText(), index.readText())
    }

    @Test
    fun `schema tasks exist only in the application module`() {
        val project = TestProject().settings("lib").file("build.gradle.kts", """
            plugins { id("io.github.spliterash.spcore.application") }
        """).file("lib/build.gradle.kts", """
            plugins { id("io.github.spliterash.spcore") }
        """)
        val root = project.build("tasks", "--all").output
        val lib = project.build(":lib:tasks", "--all").output
        for (task in listOf("spCoreAssembleSchema", "spCoreUpdateSchema", "spCoreVerifySchema")) {
            assertTrue(task in root, "root must have $task")
            assertFalse(task in lib, "lib must not have $task")
        }
    }
}
