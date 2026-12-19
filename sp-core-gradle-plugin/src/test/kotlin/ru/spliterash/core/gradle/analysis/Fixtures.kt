@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.gradle.analysis

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import org.junit.jupiter.api.Assertions.assertEquals
import java.io.File
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/** Spring and sp-core types the analysis recognises by descriptor, as stubs with the same names. */
private val SPRING_STUBS = listOf("""
    package org.springframework.graphql.data.method.annotation
    annotation class MutationMapping(val name: String = "", val value: String = "")
    annotation class SchemaMapping(val field: String = "", val value: String = "", val typeName: String = "")
    annotation class QueryMapping(val name: String = "", val value: String = "")
    annotation class SubscriptionMapping(val name: String = "", val value: String = "")
    annotation class BatchMapping(val field: String = "", val value: String = "", val typeName: String = "")
    annotation class Argument(val name: String = "", val value: String = "")
""".trimIndent(), """
    package reactor.core.publisher
    class Flux<T> { companion object { fun <T> empty(): Flux<T> = Flux() } }
""".trimIndent(), """
    package org.springframework.context.event
    annotation class EventListener
""".trimIndent(), """
    package org.springframework.context
    interface ApplicationEventPublisher { fun publishEvent(event: Any) }
""".trimIndent(), """
    package jakarta.persistence.criteria
    interface CriteriaQuery<T>
""".trimIndent(), """
    package jakarta.persistence
    interface Query
    interface TypedQuery<T> : Query
    interface EntityManager {
        fun createQuery(query: String): Query
        fun <T> createQuery(query: String, type: Class<T>): TypedQuery<T>
        fun <T> createQuery(query: jakarta.persistence.criteria.CriteriaQuery<T>): TypedQuery<T>
        fun createNativeQuery(query: String): Query
    }
""".trimIndent(), """
    package org.springframework.data.jpa.repository
    annotation class Query(val value: String = "")
""".trimIndent())

internal object Fixtures {
    /** The real sources of sp-core-annotations plus the Spring stubs, compiled once. */
    val base: File by lazy {
        val annotations = File(System.getProperty("spcore.annotationsSrc")).walkTopDown().filter { it.extension == "kt" }
            .map { SourceFile.kotlin(it.name, it.readText()) }.toList()
        val stubs = SPRING_STUBS.mapIndexed { i, s -> SourceFile.kotlin("Stub$i.kt", s) }
        compileFiles(annotations + stubs, emptyList())
    }

    /** Only the Spring stubs: stands for a third-party library that declares @MutationMapping. */
    val stubs: File by lazy { compileFiles(SPRING_STUBS.mapIndexed { i, s -> SourceFile.kotlin("Stub$i.kt", s) }, emptyList()) }

    fun compile(sources: List<String>, classpath: List<File> = emptyList(), args: List<String> = emptyList()): File =
        compileFiles(sources.mapIndexed { i, s -> SourceFile.kotlin("Source$i.kt", withImports(s.trimIndent())) }, listOf(base) + classpath, args)

    private const val IMPORTS = """
        import ru.spliterash.core.annotations.*
        import org.springframework.graphql.data.method.annotation.*
        import org.springframework.context.event.EventListener
        import org.springframework.context.ApplicationEventPublisher
    """

    /** Fixtures write only `package app`; the usual imports are added so each snippet stays short. */
    private fun withImports(source: String) = if (source.startsWith("package app")) source.replaceFirst("\n", "\n" + IMPORTS.trimIndent() + "\n") else source

    private fun compileFiles(files: List<SourceFile>, classpath: List<File>, args: List<String> = emptyList()): File {
        val compilation = KotlinCompilation().apply {
            sources = files
            classpaths = classpath
            inheritClassPath = false
            kotlincArguments = args
            workingDir = Files.createTempDirectory("spcore-fixture").toFile()
        }
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        return result.outputDirectory
    }

    fun jar(dir: File): File {
        val jar = Files.createTempFile("spcore-fixture", ".jar").toFile()
        JarOutputStream(jar.outputStream()).use { out ->
            dir.walkTopDown().filter { it.isFile }.forEach { f ->
                out.putNextEntry(JarEntry(f.relativeTo(dir).invariantSeparatorsPath))
                out.write(f.readBytes())
                out.closeEntry()
            }
        }
        return jar
    }

    /** Compiles [sources] on top of [libs] and loads annotations, libs and the module as one analysis scope. */
    fun scope(vararg sources: String, libs: List<File> = emptyList(), args: List<String> = emptyList()): Scope {
        val main = compile(sources.toList(), libs, args)
        return ScopeLoader.load(listOf("annotations" to base) + libs.mapIndexed { i, l -> "lib$i" to l } + listOf("main" to main))
    }

    fun analyze(vararg sources: String, libs: List<File> = emptyList(), args: List<String> = emptyList()): Pair<AnalysisResult, Scope> {
        val scope = scope(*sources, libs = libs, args = args)
        return CallGraphAnalyzer(scope.index).analyze(EntryPoints.find(scope.index)) to scope
    }

    /** Simple names of the error types of the operation of the given mutation field, sorted. */
    fun AnalysisResult.errorsOf(field: String): List<String> =
        operations.single { it.entry.field == field }.errors.map { ErrorNaming.typeName(it) }.sorted()
}

/** Error classes shared by most fixtures. */
const val ERRORS = """
    package app
    class NoMoneyException : DomainErrorException("no money")
    class NotFoundException : CommonErrorException("not found")
    class VersionConflictException : CommonErrorException("version conflict")
    class Order
"""
