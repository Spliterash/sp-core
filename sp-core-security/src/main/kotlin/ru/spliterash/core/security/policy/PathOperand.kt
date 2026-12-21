package ru.spliterash.core.security.policy

/**
 * A path from the entity of the grant. [owners] holds, for every segment, the GraphQL type that has the field, so the
 * evaluator needs neither reflection nor a type search; the last segment may be `id`, also of a reference (the foreign key).
 */
data class PathOperand(val segments: List<String>, val owners: List<String>, val type: ValueType) : Operand {
    init {
        require(segments.isNotEmpty() && segments.size == owners.size) { "a path needs one owner per segment" }
    }

    override fun toString(): String = segments.joinToString(".")
}
