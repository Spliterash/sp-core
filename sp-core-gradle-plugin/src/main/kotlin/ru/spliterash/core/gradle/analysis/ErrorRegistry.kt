package ru.spliterash.core.gradle.analysis

internal enum class ErrorCategory { COMMON, DOMAIN }

/** An error class that appears in the API: [type] is its GraphQL type name, [className] its binary name with dots. */
internal class ErrorInfo(val type: String, val className: String, val category: ErrorCategory, val fields: List<String> = emptyList()) {
    val code: String get() = ErrorNaming.code(type)
}

internal object ErrorRegistry {
    private const val ANNOTATIONS = "ru.spliterash.core.annotations."

    /** Fields the standard errors carry besides code and message; the runtime serializer of each is in sp-core-graphql. */
    private val STANDARD = mapOf(
        ANNOTATIONS + "NotFoundException" to listOf("type: String!", "id: ID!"),
        ANNOTATIONS + "VersionConflictException" to listOf("currentVersion: Int!", "current: Entity"),
        ANNOTATIONS + "ValidationFailedException" to listOf("violations: [Violation!]!"),
        ANNOTATIONS + "IllegalTransitionException" to listOf("event: String!", "from: String!", "failedGuards: [String!]!"),
        ANNOTATIONS + "HasReferencesException" to listOf("references: [ReferenceGroup!]!"),
        ANNOTATIONS + "BulkFailedException" to listOf("items: [BulkItemFailure!]!"),
    )

    /** Maps every reachable error class to its type; two different classes with one type name fail the build. */
    fun build(operations: List<OperationErrors>, index: ClassIndex, model: ApiModel = ApiModel.EMPTY): Map<String, ErrorInfo> {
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
        val declared = model.errors.associateBy { it.className }
        return classes.associateWith { cls ->
            val dotted = cls.replace('/', '.')
            val category = when {
                index.isSubtype(cls, ApiTypes.COMMON) -> ErrorCategory.COMMON
                index.isSubtype(cls, ApiTypes.DOMAIN) -> ErrorCategory.DOMAIN
                else -> throw SpCoreAnalysisException("Error class $dotted extends neither CommonErrorException nor DomainErrorException")
            }
            val fields = STANDARD[dotted] ?: declared[dotted]?.fields?.map { it.name + ": " + sdl(it.type) }.orEmpty()
            ErrorInfo(ErrorNaming.typeName(cls), dotted, category, fields)
        }
    }

    private val SCALARS = mapOf("STRING" to "String", "INT" to "Int", "LONG" to "Long", "DOUBLE" to "Float", "BOOLEAN" to "Boolean", "ID" to "ID", "INSTANT" to "Instant", "DURATION" to "Duration")

    private fun sdl(t: TypeR): String = (if (t.list) "[" + (SCALARS[t.kind] ?: t.name) + "!]" else SCALARS[t.kind] ?: t.name) + if (t.nullable) "" else "!"
}
