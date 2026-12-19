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
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import java.io.File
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

/** `spCoreGenerateMigration --name=add_price`: writes the next `V<n>__<name>.sql`; `--baseline` rewrites the whole schema into `V1__init.sql`. */
@DisableCachingByDefault(because = "writes into the source tree")
abstract class SpCoreGenerateMigrationTask : SpCoreMigrationTask() {
    @get:Input
    @get:Optional
    @get:Option(option = "name", description = "Name of the migration, for example add_price")
    abstract val migrationName: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "baseline", description = "Rewrite V1__init.sql with the whole schema and delete the other versions")
    abstract val baseline: Property<Boolean>

    @TaskAction
    fun generate() {
        val baseline = baseline.getOrElse(false)
        val name = if (baseline) "init" else migrationName.orNull ?: throw GradleException("Give the migration a name: --name=add_price")
        if (!Regex("[a-z0-9_]+").matches(name)) throw GradleException("The migration name must be snake_case ([a-z0-9_]): $name")
        val dir = directory.get().asFile
        // Flyway already creates the schemas of the application before V1, and extensions may exist.
        val sql = diff(baseline).sql
            .replace(Regex("^CREATE SCHEMA ", RegexOption.MULTILINE), "CREATE SCHEMA IF NOT EXISTS ")
            .replace(Regex("^CREATE EXTENSION (?!IF NOT EXISTS)", RegexOption.MULTILINE), "CREATE EXTENSION IF NOT EXISTS ")
        if (sql.isEmpty()) {
            logger.lifecycle("sp-core: the migrations already match the model, nothing generated.")
            return
        }
        val existing = dir.listFiles { f -> VERSIONED.matches(f.name) }.orEmpty()
        val version = if (baseline) 1 else (existing.maxOfOrNull { VERSIONED.matchEntire(it.name)!!.groupValues[1].toInt() } ?: 0) + 1
        if (baseline) existing.forEach(File::delete)
        val file = File(dir, "V${version}__$name.sql").also { dir.mkdirs() }
        // The plan sets session timeouts; Flyway reuses the connection for the next files.
        val resets = listOf("statement_timeout", "lock_timeout").filter { it in sql }.joinToString("") { "\nRESET $it;" }
        file.writeText("-- Generated by spCoreGenerateMigration (pg-schema-diff). Review before commit.\n$sql$resets\n")
        logger.lifecycle("sp-core: wrote ${file.path}")
    }

    private companion object {
        val VERSIONED = Regex("V(\\d+)__.*\\.sql")
    }
}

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
