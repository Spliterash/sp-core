package ru.spliterash.core.gradle.analysis

/** An error class that appears in the API: [type] is its GraphQL type name, [className] its binary name with dots. */
internal class ErrorInfo(val type: String, val className: String, val category: ErrorCategory, val fields: List<String> = emptyList()) {
    val code: String get() = ErrorNaming.code(type)
}
