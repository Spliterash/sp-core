@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.configureKsp
import com.tschuchort.compiletesting.useKsp2
import java.io.File

class KspRun(val result: JvmCompilationResult, private val workingDir: File) {
    /** Files KSP wrote as resources, by path relative to the resource root. */
    val resources: Map<String, ByteArray> by lazy {
        workingDir.walkTopDown().filter { it.isFile && "/ksp/" in it.path && it.path.contains("/META-INF/") }
            .associate { it.path.substringAfter("/META-INF/").let { p -> "META-INF/$p" } to it.readBytes() }
    }
}

fun runKsp(source: String, options: Map<String, String> = mapOf("spcore.module" to ":test", "spcore.version" to "0.1.0")): KspRun {
    val compilation = KotlinCompilation().apply {
        sources = listOf(SourceFile.kotlin("Source.kt", source))
        inheritClassPath = true
        useKsp2()
        configureKsp {
            symbolProcessorProviders += SpCoreProcessorProvider()
            processorOptions.putAll(options)
        }
    }
    return KspRun(compilation.compile(), compilation.workingDir)
}
