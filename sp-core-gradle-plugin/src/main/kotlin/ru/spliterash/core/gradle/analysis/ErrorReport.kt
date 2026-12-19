package ru.spliterash.core.gradle.analysis

/**
 * `build/sp-core/error-inference.txt`: the errors the analysis derived for every operation with the call chain behind each,
 * and the call sites where class hierarchy analysis is wide, for a human to review.
 */
internal object ErrorReport {
    fun render(analysis: AnalysisResult, errors: Map<String, ErrorInfo>): String = buildString {
        for (op in analysis.operations.sortedWith(compareBy({ it.entry.kind }, { it.entry.field ?: "" }, { it.entry.method.key }))) {
            append(op.entry.kind.name.lowercase()).append(' ').append(op.entry.field ?: op.entry.method.key).append(": ")
            append(op.errors.map { errors.getValue(it).type }.sorted().joinToString(", ").ifEmpty { "-" }).append('\n')
            for (e in op.errors.sortedBy { errors.getValue(it).type }) {
                append("  ").append(errors.getValue(e).type).append(" (").append(e.replace('/', '.')).append(")\n")
                append("    ").append(analysis.chains[op.entry.method.key to e].orEmpty().joinToString(" -> ")).append('\n')
            }
        }
        if (analysis.wideCalls.isNotEmpty()) {
            append("\nwide calls (class hierarchy analysis)\n")
            analysis.wideCalls.forEach { append("  ").append(it).append('\n') }
        }
    }
}
