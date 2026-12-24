package ru.spliterash.core.ksp

/** A class stored in a JSON column: a data class ([subtypes] empty) or the root of a sealed hierarchy. */
data class JsonModel(val fqn: String, val name: String, val fields: List<FieldModel>, val poly: Boolean, val subtypes: List<SubtypeModel>, val parent: String?) {
    companion object {
        /** Whether a value of [fqn] can contain another value of [fqn], at any depth. */
        fun recursive(fqn: String, json: Map<String, JsonModel>): Boolean {
            fun next(type: String) = json[type]?.let { m -> m.subtypes.map { it.fqn } + m.fields.map { it.type.fqn } }.orEmpty()
            val seen = HashSet<String>()
            val queue = ArrayDeque(next(fqn))
            while (queue.isNotEmpty()) {
                val type = queue.removeFirst()
                if (type == fqn) return true
                if (seen.add(type)) queue += next(type)
            }
            return false
        }
    }
}
