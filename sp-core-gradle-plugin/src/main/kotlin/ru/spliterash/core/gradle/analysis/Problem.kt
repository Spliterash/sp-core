package ru.spliterash.core.gradle.analysis

internal class Problem(val owner: String, val method: String, val sourceFile: String?, val line: Int, val message: String) {
    val location: String get() = "${owner.replace('/', '.')}.$method (${sourceFile ?: "?"}:$line)"
}
