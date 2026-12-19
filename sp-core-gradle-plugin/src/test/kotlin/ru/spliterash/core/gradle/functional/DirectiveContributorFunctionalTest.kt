package ru.spliterash.core.gradle.functional

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.SpCoreVersion
import java.io.File

class DirectiveContributorFunctionalTest {
    private fun File.schema() = File(this, "build/generated/sp-core/resources/META-INF/sp-core/schema.graphqls").readText()

    @Test
    fun `a contributor on the processor classpath adds its directive to the schema`() {
        val project = applicationProject().file("economy/build.gradle.kts", """
            plugins { id("io.github.spliterash.spcore") }
            dependencies { add("ksp", "io.github.spliterash.spcore:sp-core-test-contributor:${SpCoreVersion.VALUE}") }
        """)
        project.build("spCoreAssembleSchema")
        val schema = project.dir.schema()
        assertTrue("directive @audit(level: Int!) on OBJECT | FIELD_DEFINITION" in schema, schema)
        assertTrue("type Order @audit(level : 1)" in schema, schema)
        assertTrue("id: ID! @audit(level : 3)" in schema, schema)
    }

    @Test
    fun `without a contributor the schema has no such directive`() {
        val project = applicationProject()
        project.build("spCoreAssembleSchema")
        assertEquals(false, "@audit" in project.dir.schema())
    }
}
