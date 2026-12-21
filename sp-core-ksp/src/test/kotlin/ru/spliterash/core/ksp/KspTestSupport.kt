@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.configureKsp
import com.tschuchort.compiletesting.useKsp2
import java.io.File

class KspRun(val result: JvmCompilationResult, private val workingDir: File) {
    /** The Kotlin sources KSP generated, by file name. */
    fun generatedSources(): Map<String, String> =
        workingDir.walkTopDown().filter { it.isFile && it.extension == "kt" && "/ksp/sources/" in it.path }.associate { it.name to it.readText() }

    /** Files KSP wrote as resources, by path relative to the resource root. */
    val resources: Map<String, ByteArray> by lazy {
        workingDir.walkTopDown().filter { it.isFile && "/ksp/" in it.path && it.path.contains("/META-INF/") }
            .associate { it.path.substringAfter("/META-INF/").let { p -> "META-INF/$p" } to it.readBytes() }
    }
}

fun runKsp(
    source: String,
    options: Map<String, String> = mapOf("spcore.module" to ":test", "spcore.version" to "0.1.0"),
    contributors: List<SchemaDirectiveContributor>? = null,
    moreSources: List<String> = emptyList(),
): KspRun {
    val compilation = KotlinCompilation().apply {
        sources = listOf(SourceFile.kotlin("Source.kt", source)) + moreSources.mapIndexed { i, text -> SourceFile.kotlin("More$i.kt", text) }
        inheritClassPath = true
        // Fixtures may inline functions of sp-core modules, which are compiled for Java 21.
        jvmTarget = "21"
        useKsp2()
        configureKsp {
            symbolProcessorProviders += SpCoreProcessorProvider(contributors)
            processorOptions.putAll(options)
        }
    }
    return KspRun(compilation.compile(), compilation.workingDir)
}

/** A small entity with actions: the model the processor tests run on. */
const val MODEL = """
import jakarta.persistence.Entity
import ru.spliterash.core.annotations.Action
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.EntityActions
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Searchable
import ru.spliterash.core.data.entity.BaseEntity

@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
class Account : BaseEntity() {
    @Input
    @Searchable
    lateinit var mail: String

    @Input
    var balance: Int = 0
}

class AccountActions : EntityActions<Account> {
    @Action
    fun zeroing(account: Account): Account = account
}
"""
