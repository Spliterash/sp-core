package ru.spliterash.core.gradle.roles

/**
 * Checks a parsed condition against the metamodel, starting at [root], and produces the typed tree the runtime reads
 * (as JSON-ready maps). Every problem is a [ConditionError] with the position of the offending part.
 */
internal class ConditionChecker(private val meta: Metamodel, private val root: String) {
    fun check(s: Syn): Map<String, Any?> = when (s) {
        is SOr -> mapOf("t" to "or", "items" to s.items.map(::check))
        is SAnd -> mapOf("t" to "and", "items" to s.items.map(::check))
        is SNot -> mapOf("t" to "not", "item" to check(s.item))
        is SIsNull -> mapOf("t" to "isNull", "path" to path(s.path).second, "negated" to s.negated)
        is SIn -> {
            val (type, json) = path(s.path)
            mapOf("t" to "in", "path" to json, "values" to s.values.map { literal(it, type) })
        }
        is SCmp -> compare(s)
        is SPredicate -> predicate(s)
    }

    private fun predicate(s: SPredicate): Map<String, Any?> {
        var owner = root
        val owners = ArrayList<String>()
        val prefix = s.path.segments.dropLast(1)
        for (seg in prefix) {
            val entity = meta.entities[owner] ?: throw ConditionError(seg.at, "unknown type '${owner}'")
            val field = entity.fields.firstOrNull { it.name == seg.name }
                ?: throw ConditionError(seg.at, "'${owner}' has no field '${seg.name}' (known: ${entity.fields.joinToString { it.name }})")
            if (field.type.list) throw ConditionError(seg.at, "'${seg.name}' is a collection: a condition cannot go through collections or arrays")
            if (field.type.kind != "ENTITY") throw ConditionError(seg.at, "'${seg.name}' is not a reference: only to-one references can prefix a predicate")
            owners += owner
            owner = field.type.name
        }
        val pred = s.path.segments.last()
        val entity = meta.entities[owner] ?: throw ConditionError(pred.at, "unknown type '${owner}'")
        val known = meta.predicates[owner].orEmpty()
        if (pred.name !in known) {
            if (entity.fields.any { it.name == pred.name }) {
                throw ConditionError(pred.at, "expected a comparison, 'in' or 'is null' after field '${pred.name}' of '${owner}'")
            }
            val hint = if (known.isEmpty()) "" else " (known predicates: ${known.sorted().joinToString()})"
            throw ConditionError(pred.at, "'${owner}' has no security predicate '${pred.name}'$hint")
        }
        return mapOf("t" to "pred", "entity" to owner, "name" to pred.name, "path" to prefix.map { it.name }, "owners" to owners)
    }

    private fun compare(s: SCmp): Map<String, Any?> {
        for (side in listOf(s.left, s.right)) if (side is SLit && side.kind == "NULL") throw ConditionError(side.at, "null cannot be compared with '${s.op}': write 'is null' or 'is not null'")
        val l = typed(s.left)
        val r = typed(s.right)
        // A literal takes the type of the other side.
        val left = if (s.left is SLit && s.right !is SLit) literal(s.left, r.first) to r.first else l.second to l.first
        val right = if (s.right is SLit && s.left !is SLit) literal(s.right, l.first) to l.first else r.second to r.first
        val lt = left.second
        val rt = right.second
        val compatible = (lt.numeric && rt.numeric) || (lt.kind == rt.kind && lt.enumName == rt.enumName)
        if (!compatible) throw ConditionError(s.right.at, "incompatible types: ${lt} and ${rt}")
        if (s.op !in setOf("==", "!=") && !(lt.numeric || lt.kind in setOf("STRING", "INSTANT", "DURATION"))) {
            throw ConditionError(s.at, "'${s.op}' does not apply to ${lt}")
        }
        return mapOf("t" to "cmp", "op" to s.op, "left" to left.first, "right" to right.first)
    }

    /** The type and JSON of an operand; a literal on its own has no type to adopt, so it gets its natural one. */
    private fun typed(o: SOperand): Pair<VT, Map<String, Any?>> = when (o) {
        is SPath -> path(o).let { it.first to it.second }
        is SVar -> {
            val type = VARIABLES[o.name] ?: throw ConditionError(o.at, "unknown variable '$${o.name}', the variables are: ${VARIABLES.keys.joinToString { "$" + it }}")
            VT(type) to mapOf("k" to "var", "name" to o.name)
        }
        is SLit -> when (o.kind) {
            "STRING" -> VT("STRING")
            "BOOLEAN" -> VT("BOOLEAN")
            "DOUBLE" -> VT("DOUBLE")
            else -> VT("LONG")
        }.let { it to mapOf("k" to "lit", "type" to it.kind, "value" to o.value) }
    }

    private fun path(p: SPath): Pair<VT, Map<String, Any?>> {
        var owner = root
        val owners = ArrayList<String>()
        var type: VT? = null
        for ((i, seg) in p.segments.withIndex()) {
            val entity = meta.entities[owner] ?: throw ConditionError(seg.at, "unknown type '${owner}'")
            val field = entity.fields.firstOrNull { it.name == seg.name }
                ?: throw ConditionError(seg.at, "'${owner}' has no field '${seg.name}' (known: ${entity.fields.joinToString { it.name }})")
            owners += owner
            val last = i == p.segments.lastIndex
            val t = field.type
            if (t.list) throw ConditionError(seg.at, "'${seg.name}' is a collection: a condition cannot go through collections or arrays")
            when (t.kind) {
                "ENTITY" -> {
                    if (last) throw ConditionError(seg.at, "'${seg.name}' is a reference: compare its id ('${seg.name}.id')")
                    owner = t.name
                }
                "OBJECT", "POLY" -> throw ConditionError(seg.at, "'${seg.name}' is stored as JSON: a condition cannot read inside it")
                else -> {
                    if (!last) throw ConditionError(p.segments[i + 1].at, "'${seg.name}' is a value of type ${t.kind.lowercase()}, it has no fields")
                    type = VT(t.kind, if (t.kind == "ENUM") t.name else null)
                }
            }
        }
        val vt = type!!
        return vt to mapOf("k" to "path", "segments" to p.segments.map { it.name }, "owners" to owners, "type" to vt.kind)
    }

    /** A literal read as a value of [expected]; the kind decides what is accepted (an enum constant, a UUID, an instant are strings). */
    private fun literal(o: SOperand, expected: VT): Map<String, Any?> {
        val l = o as? SLit ?: throw ConditionError(o.at, "a literal was expected")
        fun bad(): Nothing = throw ConditionError(l.at, "incompatible types: the literal ·${l.value}· is not a ${expected}".replace('·', '\''))
        when (l.kind) {
            "NULL" -> throw ConditionError(l.at, "null is not allowed here")
            "BOOLEAN" -> if (expected.kind != "BOOLEAN") bad()
            "DOUBLE" -> if (expected.kind != "DOUBLE") bad()
            "NUMBER" -> if (!expected.numeric) bad()
            "STRING" -> when (expected.kind) {
                "STRING" -> Unit
                "ENUM" -> {
                    val values = meta.enums[expected.enumName].orEmpty()
                    if (l.value !in values) throw ConditionError(l.at, "'${l.value}' is not a value of ${expected.enumName}, the values are: ${values.joinToString()}")
                }
                "ID" -> runCatching { java.util.UUID.fromString(l.value as String) }.getOrElse { throw ConditionError(l.at, "'${l.value}' is not a UUID") }
                "INSTANT" -> runCatching { java.time.Instant.parse(l.value as String) }.getOrElse { throw ConditionError(l.at, "'${l.value}' is not an ISO-8601 instant") }
                "DURATION" -> runCatching { java.time.Duration.parse(l.value as String) }.getOrElse { throw ConditionError(l.at, "'${l.value}' is not an ISO-8601 duration") }
                else -> bad()
            }
        }
        return mapOf("k" to "lit", "type" to expected.kind, "value" to l.value)
    }
}
