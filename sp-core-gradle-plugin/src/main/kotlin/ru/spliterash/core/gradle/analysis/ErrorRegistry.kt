package ru.spliterash.core.gradle.analysis

internal enum class ErrorCategory { COMMON, DOMAIN }

/** An error class that appears in the API: [type] is its GraphQL type name, [className] its binary name with dots. */
internal class ErrorInfo(val type: String, val className: String, val category: ErrorCategory) {
    val code: String get() = ErrorNaming.code(type)
}

internal object ErrorRegistry {
    /** Maps every reachable error class to its type; two different classes with one type name fail the build. */
    fun build(operations: List<OperationErrors>, index: ClassIndex): Map<String, ErrorInfo> {
        val classes = operations.flatMapTo(sortedSetOf()) { it.errors }
        val byType = classes.groupBy { ErrorNaming.typeName(it) }
        val conflicts = byType.filterValues { it.size > 1 }
        if (conflicts.isNotEmpty()) {
            throw SpCoreAnalysisException(
                conflicts.entries.joinToString("\n") { (type, names) ->
                    "Error type name '$type' is produced by several classes: ${names.joinToString { it.replace('/', '.') }}; rename one of them"
                },
            )
        }
        return classes.associateWith { cls ->
            val category = when {
                index.isSubtype(cls, ApiTypes.COMMON) -> ErrorCategory.COMMON
                index.isSubtype(cls, ApiTypes.DOMAIN) -> ErrorCategory.DOMAIN
                else -> throw SpCoreAnalysisException("Error class ${cls.replace('/', '.')} extends neither CommonErrorException nor DomainErrorException")
            }
            ErrorInfo(ErrorNaming.typeName(cls), cls.replace('/', '.'), category)
        }
    }
}
