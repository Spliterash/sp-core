package ru.spliterash.core.gradle.analysis

/** A handler of the exception table: [id] is the instruction index of its label, [type] is null for finally/synchronized. */
internal data class Handler(val id: Int, val type: String?)
