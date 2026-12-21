package ru.spliterash.core.gradle.migration

import org.flywaydb.core.Flyway
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import javax.inject.Inject

/** What both migration tasks share: the application classpath, the migration directory and the diff of migrated schema against the model. */
@DisableCachingByDefault(because = "starts containers")
abstract class SpCoreMigrationTask : DefaultTask() {
    /** Classes and resources of the application with its runtime classpath: the model, the static SQL and sp-core itself. */
    @get:Classpath
    abstract val applicationClasspath: ConfigurableFileCollection

    @get:Input
    abstract val basePackages: ListProperty<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val migrationFiles: ConfigurableFileCollection

    @get:Internal
    abstract val directory: DirectoryProperty

    @get:Internal
    abstract val pgSchemaDiffBinary: RegularFileProperty

    @get:Input
    abstract val planArguments: ListProperty<String>

    @get:Input
    abstract val postgresImage: Property<String>

    @get:Inject
    protected abstract val execOperations: ExecOperations

    /** Result of comparing the migrated schema with the reference: [sql] is empty when they are equal. */
    protected class Diff(val sql: String)

    /**
     * Migrates a database with the existing files (or leaves it empty for [baseline]), builds the reference schema into
     * another one and plans the difference.
     */
    protected fun diff(baseline: Boolean): Diff {
        val tool = pgSchemaDiffBinary.asFile.orNull?.let { PgSchemaDiffTool.Binary(it) } ?: PgSchemaDiffTool.Docker
        PostgresLab(postgresImage.get(), tool).use { lab ->
            listOf(MIGRATED, REFERENCE, SCRATCH).forEach(lab::createDatabase)
            if (!baseline) migrate(lab)
            buildReference(lab)
            // The Flyway bookkeeping table is not part of the model.
            lab.execute(MIGRATED, "DROP TABLE IF EXISTS public.flyway_schema_history;")
            val plan = lab.plan(MIGRATED, REFERENCE, SCRATCH, planArguments.get())
            if (plan.exitCode != 0) throw GradleException("pg-schema-diff failed (exit ${plan.exitCode}): ${plan.error}")
            val from = ExclusionConstraints.read(lab, MIGRATED)
            val to = ExclusionConstraints.read(lab, REFERENCE)
            val sql = ExclusionConstraints.repair(plan.sql, from, to)
            if (sql.isBlank() && from != to) throw GradleException("EXCLUDE constraints differ between migrations and model:\n$from\n$to")
            return Diff(sql.trim())
        }
    }

    private fun migrate(lab: PostgresLab) {
        val location = directory.get().asFile.takeIf { it.isDirectory } ?: return
        Flyway.configure(this::class.java.classLoader)
            .dataSource(lab.jdbcUrl(MIGRATED), lab.user, lab.password)
            .locations("filesystem:" + location.absolutePath)
            .schemas("public", "history").createSchemas(true)
            .load().migrate()
    }

    private fun buildReference(lab: PostgresLab) {
        execOperations.javaexec {
            it.classpath = applicationClasspath
            it.mainClass.set(REFERENCE_MAIN)
            it.args("--url", lab.jdbcUrl(REFERENCE), "--user", lab.user, "--password", lab.password, "--packages", basePackages.get().joinToString(","))
        }
    }

    private companion object {
        const val MIGRATED = "migrated"
        const val REFERENCE = "reference"
        const val SCRATCH = "scratch"
        const val REFERENCE_MAIN = "ru.spliterash.core.data.schema.ReferenceSchemaMain"
    }
}
