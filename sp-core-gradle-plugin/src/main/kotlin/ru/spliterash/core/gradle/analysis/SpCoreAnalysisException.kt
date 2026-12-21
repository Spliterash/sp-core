package ru.spliterash.core.gradle.analysis

/** The build must stop: the message already names every cause. */
internal class SpCoreAnalysisException(message: String) : RuntimeException(message)
