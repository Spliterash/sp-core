package ru.spliterash.core.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import ru.spliterash.core.gradle.migration.SpCoreExtension
import ru.spliterash.core.gradle.migration.SpCoreGenerateMigrationTask
import ru.spliterash.core.gradle.migration.SpCoreMigrationTask
import ru.spliterash.core.gradle.migration.SpCoreMigrationsExtension
import ru.spliterash.core.gradle.migration.SpCoreVerifyMigrationsTask

/**
 * `io.github.spliterash.spcore.application`: the module plugin plus the schema pipeline.
 *
 * `spCoreAssembleSchema` writes `META-INF/sp-core/{schema.graphqls,manifest.json}` into a generated resource directory
 * that is part of the main source set, so `processResources` and every jar of the application contain them.
 */
class SpCoreApplicationPlugin : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        pluginManager.apply(SpCoreModulePlugin::class.java)
        val main = extensions.getByType(SourceSetContainer::class.java).getByName("main")
        val generated = layout.buildDirectory.dir("generated/sp-core/resources")

        val assemble = tasks.register("spCoreAssembleSchema", SpCoreAssembleSchemaTask::class.java) { task ->
            task.group = GROUP
            task.description = "Derives mutation errors from bytecode, assembles and validates the GraphQL schema and the manifest."
            task.outputDirectory.convention(generated)
            task.moduleName.convention(path)
            task.reportFile.convention(layout.buildDirectory.file("sp-core/error-inference.txt"))
            task.rolesDirectory.fileProvider(provider { layout.projectDirectory.dir("src/main/resources/roles").asFile.takeIf { it.isDirectory } })
            task.spCoreVersion.convention(SpCoreVersion.VALUE)
            task.projectClasses.from(main.output.classesDirs)
            task.projectResources.from(provider { main.resources.srcDirs.filter { it != generated.get().asFile } })
            // The index of the module itself is written by KSP into its own resource directory, not into a source directory.
            task.projectResources.from(layout.buildDirectory.dir("generated/ksp/main/resources")).builtBy("kspKotlin")

            val view = configurations.getByName("runtimeClasspath").incoming.artifactView { v ->
                v.componentFilter { ScopeFilter.accepts(it) }
            }
            val artifacts = view.artifacts.resolvedArtifacts
            task.dependencyArtifacts.from(artifacts.map { all -> all.map(ResolvedArtifactResult::getFile) })
            task.dependencyNames.set(artifacts.map { all -> all.map { it.id.componentIdentifier.displayName } })
        }
        main.resources.srcDir(assemble.flatMap { it.outputDirectory })

        val schemaFile = layout.projectDirectory.file(SCHEMA_FILE)
        val assembledSchema = assemble.flatMap { it.outputDirectory.file(SpCoreAssembleSchemaTask.SCHEMA) }
        val update = tasks.register("spCoreUpdateSchema", SpCoreUpdateSchemaTask::class.java) { task ->
            task.group = GROUP
            task.description = "Copies the assembled schema to $SCHEMA_FILE."
            task.assembled.set(assembledSchema)
            task.committed.set(schemaFile)
        }
        val verify = tasks.register("spCoreVerifySchema", SpCoreVerifySchemaTask::class.java) { task ->
            task.group = GROUP
            task.description = "Fails when $SCHEMA_FILE differs from the assembled schema."
            task.mustRunAfter(update)
            task.assembled.set(assembledSchema)
            // A missing file is reported by the task itself, with the hint; as a declared input it would fail validation first.
            task.committed.fileProvider(provider { schemaFile.asFile.takeIf { it.isFile } })
        }
        tasks.named("check") { it.dependsOn(verify) }
        registerMigrations(main)
        registerStateMachines(main, assemble)
        Unit
    }

    /**
     * Machines are drawn and described by running them (`ExportMain` of sp-core-state-machine) on the runtime classpath; the same run
     * gives the schema the initial and terminal states of the `@stateMachine` directive. An application without the module skips all of it.
     */
    private fun Project.registerStateMachines(main: SourceSet, assemble: TaskProvider<SpCoreAssembleSchemaTask>) {
        val runtime = configurations.getByName("runtimeClasspath")
        val module = runtime.incoming.artifactView { v -> v.componentFilter { it.displayName.contains("sp-core-state-machine") } }.files
        val work = layout.buildDirectory.dir("sp-core/state-machines")
        val diagrams = work.map { it.dir("diagrams") }
        val summary = work.map { it.file("summary.json") }
        val kspResources = layout.buildDirectory.dir("generated/ksp/main/resources")
        val export = tasks.register("spCoreExportStateMachines", JavaExec::class.java) { task ->
            task.group = GROUP
            task.description = "Runs the state machines without Spring: checks their tables, writes the diagrams and the summary for the schema."
            task.mainClass.set("ru.spliterash.core.statemachine.tooling.ExportMain")
            task.classpath(main.output.classesDirs, kspResources, runtime)
            task.dependsOn(tasks.matching { it.name == "kspKotlin" })
            task.argumentProviders.add { listOf("--out", diagrams.get().asFile.path, "--summary", summary.get().asFile.path) }
            task.outputs.dir(work)
            // A machine that was removed must not leave its diagram behind.
            task.doFirst { work.get().asFile.deleteRecursively() }
            task.onlyIf("sp-core-state-machine is on the runtime classpath") { !module.isEmpty }
        }
        val update = tasks.register("spCoreStateDiagrams", SpCoreStateDiagramsTask::class.java) { task ->
            task.group = GROUP
            task.description = "Writes the Mermaid diagram of every state machine to docs/state-machines."
            task.generated.set(diagrams)
            task.committed.set(layout.projectDirectory.dir(SpCoreVerifyStateDiagramsTask.DOCS_DIR))
            task.dependsOn(export)
            task.onlyIf("the machines were exported") { diagrams.get().asFile.isDirectory }
        }
        val verify = tasks.register("spCoreVerifyStateDiagrams", SpCoreVerifyStateDiagramsTask::class.java) { task ->
            task.group = GROUP
            task.description = "Fails when a diagram in docs/state-machines differs from its machine."
            task.mustRunAfter(update)
            task.generated.set(diagrams)
            task.committed.fileProvider(provider { layout.projectDirectory.dir(SpCoreVerifyStateDiagramsTask.DOCS_DIR).asFile.takeIf { it.isDirectory } })
            task.dependsOn(export)
            task.onlyIf("the machines were exported") { diagrams.get().asFile.isDirectory }
        }
        tasks.named("check") { it.dependsOn(verify) }
        assemble.configure { task ->
            task.dependsOn(export)
            task.stateMachines.fileProvider(provider { summary.get().asFile.takeIf { it.isFile } })
        }
    }

    private fun Project.registerMigrations(main: SourceSet) {
        val migrations = extensions.create("spCoreMigrationsDefaults", SpCoreMigrationsExtension::class.java)
        extensions.create("spCore", SpCoreExtension::class.java, migrations)
        migrations.directory.convention(layout.projectDirectory.dir("src/main/resources/db/migration"))
        migrations.planArguments.convention(emptyList())
        migrations.postgresImage.convention("postgres:17-alpine")
        val runtime = configurations.getByName("runtimeClasspath")
        fun <T : SpCoreMigrationTask> TaskProvider<T>.wire(description: String) = configure { task ->
            task.group = GROUP
            task.description = description
            task.applicationClasspath.from(main.output, runtime)
            task.basePackages.set(migrations.basePackages)
            task.directory.set(migrations.directory)
            task.migrationFiles.from(migrations.directory.map { it.asFileTree })
            task.pgSchemaDiffBinary.set(migrations.pgSchemaDiffBinary)
            task.planArguments.set(migrations.planArguments)
            task.postgresImage.set(migrations.postgresImage)
        }
        tasks.register("spCoreGenerateMigration", SpCoreGenerateMigrationTask::class.java).wire("Writes the next Flyway migration from the difference between migrations and the entity model.")
        val verify = tasks.register("spCoreVerifyMigrations", SpCoreVerifyMigrationsTask::class.java).also {
            it.wire("Fails when the migrations do not produce the entity model.")
            // An application that has not set up migrations (no basePackages) is not checked.
            it.configure { task -> task.onlyIf("spCore.migrations.basePackages is configured") { task.basePackages.get().isNotEmpty() } }
        }
        tasks.named("check") { it.dependsOn(verify) }
    }

    private companion object {
        const val GROUP = "sp-core"
        const val SCHEMA_FILE = "schema.graphqls"
    }
}
