package ru.spliterash.core.gradle.migration

import org.gradle.api.GradleException
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/** Fails with the SQL of the missing changes when the migrations do not produce the model. It is part of `check`. */
@DisableCachingByDefault(because = "starts containers")
abstract class SpCoreVerifyMigrationsTask : SpCoreMigrationTask() {
    @TaskAction
    fun verify() {
        val sql = diff(baseline = false).sql
        if (sql.isNotEmpty()) {
            throw GradleException("The migrations of ${path.substringBeforeLast(':')} do not produce the entity model. Run './gradlew ${path.substringBeforeLast(':')}:spCoreGenerateMigration --name=<name>'. Missing changes:\n$sql")
        }
    }
}
