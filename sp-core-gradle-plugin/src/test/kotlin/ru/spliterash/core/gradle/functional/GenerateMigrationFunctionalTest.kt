package ru.spliterash.core.gradle.functional

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class GenerateMigrationFunctionalTest {
    private fun TestProject.migrations() = File(dir, "src/main/resources/db/migration").listFiles().orEmpty().map { it.name }.sorted()

    private fun TestProject.migration(name: String) = File(dir, "src/main/resources/db/migration/$name").readText()

    @Test
    fun `a baseline writes the whole schema into V1 and a new column becomes the next version`() {
        val project = migrationProject(ITEM_TABLE)

        project.build("spCoreGenerateMigration", "--baseline")
        assertEquals(listOf("V1__init.sql"), project.migrations())
        println("BASELINE-FILE:\n" + project.migration("V1__init.sql"))
        assertTrue("CREATE TABLE \"public\".\"item\"" in project.migration("V1__init.sql"), project.migration("V1__init.sql"))

        setReference(project, ITEM_WITH_PRICE)
        project.build("spCoreGenerateMigration", "--name=add_price")
        assertEquals(listOf("V1__init.sql", "V2__add_price.sql"), project.migrations())
        println("V2-FILE:\n" + project.migration("V2__add_price.sql"))
        assertTrue("ADD COLUMN \"price\" integer" in project.migration("V2__add_price.sql"), project.migration("V2__add_price.sql"))
        assertFalse("flyway_schema_history" in project.migration("V2__add_price.sql"))

        // Applying the generated file leaves nothing to do.
        val again = project.build("spCoreGenerateMigration", "--name=nothing")
        assertTrue("nothing generated" in again.output, again.output)
        assertEquals(listOf("V1__init.sql", "V2__add_price.sql"), project.migrations())
    }

    @Test
    fun `a baseline of a changed model replaces the old files`() {
        val project = migrationProject(ITEM_TABLE)
        project.build("spCoreGenerateMigration", "--baseline")
        setReference(project, ITEM_WITH_PRICE)
        project.build("spCoreGenerateMigration", "--name=add_price")

        project.build("spCoreGenerateMigration", "--baseline")

        assertEquals(listOf("V1__init.sql"), project.migrations())
        assertTrue("\"price\"" in project.migration("V1__init.sql"))
    }

    @Test
    fun `a migration without a name is refused`() {
        val result = migrationProject(ITEM_TABLE).buildAndFail("spCoreGenerateMigration")
        assertTrue("--name" in result.output, result.output)
    }
}
