package ru.spliterash.core.gradle.analysis

/** Writes `META-INF/sp-core/manifest.json` in a canonical form: fixed key order, sorted lists, no whitespace. */
internal object ManifestWriter {
    fun write(version: String, operations: List<OperationErrors>, errors: Map<String, ErrorInfo>): String = buildString {
        append("{\"format\":1,\"spCoreVersion\":").append(quote(version)).append(",\"operations\":[")
        operations.sortedWith(compareBy({ it.entry.kind }, { it.entry.field ?: "" }, { it.entry.method.key })).forEachIndexed { i, op ->
            if (i > 0) append(',')
            append("{\"kind\":").append(quote(op.entry.kind.name))
            append(",\"field\":").append(op.entry.field?.let(::quote) ?: "null")
            append(",\"entry\":").append(quote(op.entry.method.key))
            append(",\"errors\":[").append(op.errors.map { errors.getValue(it).type }.sorted().joinToString(",") { quote(it) }).append("]}")
        }
        append("],\"errors\":[")
        errors.values.sortedBy { it.type }.forEachIndexed { i, e ->
            if (i > 0) append(',')
            append("{\"type\":").append(quote(e.type)).append(",\"class\":").append(quote(e.className))
            append(",\"category\":").append(quote(e.category.name)).append('}')
        }
        append("]}\n")
    }

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c < ' ' -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }
}
