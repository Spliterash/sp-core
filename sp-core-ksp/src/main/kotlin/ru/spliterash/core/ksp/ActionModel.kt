package ru.spliterash.core.ksp

/** [field] is the name of the mutation when it is not `<name><Entity>`. */
data class ActionModel(val owner: String, val ownerFqn: String, val name: String, val function: String, val entity: String?, val params: List<ActionParam>, val result: TypeRef?, val field: String? = null, val transactional: Boolean = true) {
    /** The name of the `ActionInputMode` of the runtime; the Gradle plugin derives the schema with the same rule. */
    val inputMode: String
        get() {
            val direct = params.singleOrNull()?.takeIf { it.name == "input" && it.type.kind == Kind.OBJECT && !it.type.list && !it.type.nullable } != null
            return when {
                entity == null -> if (params.isEmpty()) "NONE" else if (direct) "DIRECT_INPUT" else "WRAPPED"
                direct -> "ENTITY_FLATTENED_INPUT"
                else -> "ENTITY_WRAPPED"
            }
        }
}
