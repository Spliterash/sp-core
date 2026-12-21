package ru.spliterash.core.gradle.analysis

/** Writes `META-INF/sp-core/manifest.json` in a canonical form: fixed key order, sorted lists, no whitespace. */
internal object ManifestWriter {
    fun write(version: String, operations: List<OperationErrors>, errors: Map<String, ErrorInfo>, model: ApiModel = ApiModel.EMPTY, policyJson: String? = null): String = buildString {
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
        append("]")
        if (!model.isEmpty) appendModel(model)
        if (policyJson != null) append(",\"policy\":").append(policyJson)
        append("}\n")
    }

    private fun StringBuilder.appendModel(model: ApiModel) {
        fun strings(l: List<String>) = l.joinToString(",", "[", "]") { quote(it) }
        fun <T> list(key: String, items: List<T>, item: (T) -> String) {
            append(",\"").append(key).append("\":").append(items.joinToString(",", "[", "]") { item(it) })
        }
        list("entities", model.entities.sortedBy { it.name }) { e ->
            "{\"name\":" + quote(e.name) + ",\"className\":" + quote(e.className) + ",\"plural\":" + quote(e.plural) + ",\"table\":" + quote(e.table) +
                ",\"mutations\":" + strings(e.mutations.sorted()) + ",\"bulk\":" + e.bulk + ",\"searchable\":" + strings(e.searchable) + ",\"audited\":" + e.audited + ",\"subscribe\":" + e.subscribe +
                (e.meta?.let { ",\"meta\":{\"holder\":" + quote(it.holder) + ",\"field\":" + quote(it.field) + ",\"mutations\":" + it.mutations + ",\"restricted\":" + it.restricted + "}" } ?: "") + "}"
        }
        val constraints = model.entities.sortedBy { it.name }.flatMap { e -> e.constraints.sortedBy { it.name }.map { e to it } }
        list("constraints", constraints) { (e, c) ->
            val target = if (c.kind == "FK") e.fields.firstOrNull { it.name == c.fields.first() }?.type?.name else null
            "{\"name\":" + quote(c.name) + ",\"table\":" + quote(e.table) + ",\"kind\":" + quote(c.kind) + ",\"entity\":" + quote(e.name) +
                ",\"fields\":" + strings(c.fields) + ",\"target\":" + (target?.let(::quote) ?: "null") + "}"
        }
        list("references", model.references.sortedWith(compareBy({ it.owner }, { it.field }, { it.target }, { it.kind }))) { r ->
            "{\"owner\":" + quote(r.owner) + ",\"field\":" + quote(r.field) + ",\"target\":" + quote(r.target) + ",\"kind\":" + quote(r.kind) +
                ",\"jsonPath\":" + (r.jsonPath?.let(::quote) ?: "null") + ",\"acyclic\":" + r.acyclic + "}"
        }
        list("connections", model.connections.sortedWith(compareBy({ it.parent }, { it.name }))) { c ->
            "{\"parent\":" + quote(c.parent) + ",\"name\":" + quote(c.name) + ",\"child\":" + quote(c.child) + ",\"field\":" + (c.field?.let(::quote) ?: "null") + ",\"custom\":" + (c.function != null) + ",\"restricted\":" + c.restricted + "}"
        }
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
