package ru.spliterash.core.gradle.analysis

/** A method the analysis starts from. [field] is the Mutation field name; null for actions. */
internal class EntryPoint(val kind: OperationKind, val field: String?, val method: MethodRef)
