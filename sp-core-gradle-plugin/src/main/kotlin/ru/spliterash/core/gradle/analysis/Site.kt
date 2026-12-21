package ru.spliterash.core.gradle.analysis

internal sealed interface Site {
    /** Handlers whose range covers the instruction, in table order. */
    val covering: List<Handler>
    val line: Int
}
