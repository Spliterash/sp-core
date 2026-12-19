package ru.spliterash.core.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.work.DisableCachingByDefault
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import ru.spliterash.core.gradle.analysis.RolesInput
import ru.spliterash.core.gradle.analysis.SchemaPipeline
import ru.spliterash.core.gradle.analysis.ScopeLoader
import ru.spliterash.core.gradle.analysis.SpCoreAnalysisException

/**
 * Step 2 of the pipeline: derives the errors of every mutation and action from the bytecode of the project and of the
 * sp-core artifacts, assembles and validates the GraphQL schema and writes the manifest for the runtime.
 *
 * The task reads class directories and resource sources, never the output of `processResources`: its own output is
 * a resource directory, so reading that would be a cycle.
 */
@CacheableTask
abstract class SpCoreAssembleSchemaTask : DefaultTask() {
    /** Class directories of the application module. */
    @get:Classpath
    abstract val projectClasses: ConfigurableFileCollection

    /** Resource source directories of the application module (schema fragments, the KSP index), without the generated output. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val projectResources: ConfigurableFileCollection

    /** Jars of the projects and sp-core artifacts on the runtime classpath. */
    @get:Classpath
    abstract val dependencyArtifacts: ConfigurableFileCollection

    /** Display names of [dependencyArtifacts], in the same order. */
    @get:Input
    abstract val dependencyNames: ListProperty<String>

    @get:Input
    abstract val moduleName: Property<String>

    /** The roles directory of the application; a missing directory means no role, so every permission is denied. */
    @get:InputDirectory
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rolesDirectory: DirectoryProperty

    @get:Input
    abstract val spCoreVersion: Property<String>

    /** The machines the export wrote (initial and terminal states): the schema gets `@stateMachine` from them. Absent without machines. */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val stateMachines: RegularFileProperty

    /** Root of the generated resources; the files go to `META-INF/sp-core/` below it. */
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    /** §build/sp-core/error-inference.txt§: what the analysis derived, for a human to review. */
    @get:OutputFile
    @get:Optional
    abstract val reportFile: RegularFileProperty

    @TaskAction
    fun assemble() {
        val files = dependencyArtifacts.files.toList()
        val names = dependencyNames.get()
        check(files.size == names.size) { "dependency artifacts and their names are out of sync" }
        val roots = listOf(moduleName.get() to (projectClasses.files + projectResources.files).toList()) +
            files.mapIndexed { i, f -> names[i] to listOf(f) }
        val output = try {
            SchemaPipeline.run(ScopeLoader.loadArtifacts(roots), spCoreVersion.get(), RolesInput(rolesDirectory.orNull?.asFile, moduleName.get()), stateMachines.orNull?.asFile?.readText())
        } catch (e: SpCoreAnalysisException) {
            throw GradleException("sp-core: ${e.message}", e)
        }
        output.warnings.forEach { logger.warn("sp-core: $it") }
        val dir = outputDirectory.get().asFile.resolve("META-INF/sp-core").apply { deleteRecursively(); mkdirs() }
        dir.resolve("schema.graphqls").writeText(output.schema)
        dir.resolve("manifest.json").writeText(output.manifest)
        if (output.searchIndexes.isNotEmpty()) dir.resolve("static/after").apply { mkdirs() }.resolve("200_spcore_searchable.sql").writeText(output.searchIndexes)
        reportFile.orNull?.asFile?.let { it.parentFile.mkdirs(); it.writeText(output.report) }
    }

    internal companion object {
        const val SCHEMA = "META-INF/sp-core/schema.graphqls"
    }
}

/** Copies the assembled schema into the repository, next to the application's build script. */
@DisableCachingByDefault(because = "writes into the source tree")
abstract class SpCoreUpdateSchemaTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val assembled: RegularFileProperty

    @get:OutputFile
    abstract val committed: RegularFileProperty

    @TaskAction
    fun update() {
        assembled.get().asFile.copyTo(committed.get().asFile, overwrite = true)
    }
}

/** Fails when the committed schema differs from the assembled one. It is part of `check`. */
@DisableCachingByDefault(because = "a comparison of two files is cheaper than caching it")
abstract class SpCoreVerifySchemaTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val assembled: RegularFileProperty

    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val committed: RegularFileProperty

    @TaskAction
    fun verify() {
        val committedFile = committed.orNull?.asFile?.takeIf { it.isFile }
        if (committedFile == null || !committedFile.readBytes().contentEquals(assembled.get().asFile.readBytes())) {
            throw GradleException(
                "schema.graphqls is out of date (or missing) for $path: the schema derived from the code differs from the committed one. " +
                    "Run './gradlew spCoreUpdateSchema' and commit the result.",
            )
        }
    }
}
