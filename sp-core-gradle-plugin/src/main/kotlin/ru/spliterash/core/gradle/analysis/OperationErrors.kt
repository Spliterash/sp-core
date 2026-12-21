package ru.spliterash.core.gradle.analysis

/** Errors that can leave one entry point. */
internal class OperationErrors(val entry: EntryPoint, val errors: Set<String>)
