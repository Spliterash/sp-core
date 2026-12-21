package ru.spliterash.core.gradle.analysis

/**
 * [chains] explain every error of an operation: the key is the entry method (JVM key) and the error class, the value the call chain
 * from the entry to the throw; [wideCalls] are the call sites where class hierarchy analysis counts many targets.
 */
internal class AnalysisResult(
    val operations: List<OperationErrors>,
    val warnings: List<String>,
    val chains: Map<Pair<String, String>, List<String>> = emptyMap(),
    val wideCalls: List<String> = emptyList(),
)
