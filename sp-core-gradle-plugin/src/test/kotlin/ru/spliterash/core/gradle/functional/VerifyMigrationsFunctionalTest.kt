package ru.spliterash.core.gradle.functional

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VerifyMigrationsFunctionalTest {
    @Test
    fun `a forgotten migration fails the check with the missing SQL and passes after generation`() {
        val project = migrationProject(ITEM_TABLE)
        project.build("spCoreGenerateMigration", "--baseline")
        project.build("spCoreVerifyMigrations")

        setReference(project, ITEM_WITH_PRICE)
        val failed = project.buildAndFail("spCoreVerifyMigrations")
        assertTrue("ADD COLUMN \"price\" integer" in failed.output, failed.output)

        project.build("spCoreGenerateMigration", "--name=add_price")
        project.build("spCoreVerifyMigrations")
    }

    @Test
    fun `an empty migration directory fails against a non-empty model`() {
        val failed = migrationProject(ITEM_TABLE).buildAndFail("spCoreVerifyMigrations")
        assertTrue("CREATE TABLE \"public\".\"item\"" in failed.output, failed.output)
    }
}
