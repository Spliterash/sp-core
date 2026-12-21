package ru.spliterash.core.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

/** Writes the Mermaid diagrams the export produced into the repository (`docs/state-machines`), and removes those of machines that are gone. */
@DisableCachingByDefault(because = "writes into the source tree")
abstract class SpCoreStateDiagramsTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val generated: DirectoryProperty

    @get:OutputDirectory
    abstract val committed: DirectoryProperty

    @TaskAction
    fun update() {
        val target = committed.get().asFile.apply { mkdirs() }
        target.listFiles { f -> f.extension == "mmd" }.orEmpty().forEach(File::delete)
        generated.get().asFile.listFiles { f -> f.extension == "mmd" }.orEmpty().forEach { it.copyTo(File(target, it.name), overwrite = true) }
    }
}
