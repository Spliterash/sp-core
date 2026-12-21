package ru.spliterash.core.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

/** Fails, naming the machine, when a committed diagram differs from the one the code produces. It is part of `check`. */
@DisableCachingByDefault(because = "a comparison of two directories is cheaper than caching it")
abstract class SpCoreVerifyStateDiagramsTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val generated: DirectoryProperty

    @get:InputDirectory
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val committed: DirectoryProperty

    @TaskAction
    fun verify() {
        fun diagrams(dir: File?) = dir?.listFiles { f -> f.extension == "mmd" }.orEmpty().associate { it.nameWithoutExtension to it.readText() }
        val expected = diagrams(generated.get().asFile)
        val actual = diagrams(committed.orNull?.asFile)
        val problems = ArrayList<String>()
        for ((machine, text) in expected) when {
            machine !in actual -> problems += "$machine: the diagram is missing"
            actual.getValue(machine) != text -> problems += "$machine: the diagram differs from the machine"
        }
        for (machine in actual.keys - expected.keys) problems += "$machine: the diagram belongs to a machine that does not exist any more"
        if (problems.isNotEmpty()) {
            throw GradleException("The state diagrams in $DOCS_DIR are out of date for $path:\n" + problems.sorted().joinToString("\n") { " - $it" } + "\nRun './gradlew spCoreStateDiagrams' and commit the result.")
        }
    }

    companion object {
        const val DOCS_DIR = "docs/state-machines"
    }
}
