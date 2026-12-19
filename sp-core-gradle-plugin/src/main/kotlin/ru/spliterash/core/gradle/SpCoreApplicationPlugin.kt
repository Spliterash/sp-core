package ru.spliterash.core.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.tasks.SourceSetContainer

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
        Unit
    }

    private companion object {
        const val GROUP = "sp-core"
        const val SCHEMA_FILE = "schema.graphqls"
    }
}
