package ru.spliterash.core.security.policy

import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Evaluates a condition on one entity in memory, with the semantics of the SQL the same condition is compiled to. */
object Evaluator {
    fun allows(node: Node, entity: Any, ctx: EvalContext): Boolean = eval(node, entity, ctx) == Tri.TRUE

    fun eval(node: Node, entity: Any, ctx: EvalContext): Tri =
        eval(node, ctx, { setOf(value(it, entity, ctx)) }) { custom(it, entity, ctx) }

    /** Whether [node] holds for every row the [facts] describe. What they do not fix is unknown, so a condition on it does not follow. */
    fun follows(node: Node, facts: RowFacts, ctx: EvalContext): Boolean {
        val parent = facts.parent
        return eval(node, ctx, { path ->
            facts.values[path.segments] ?: if (parent != null && path.segments.size > 1 && path.segments.first() == facts.parentField) setOf(value(path, parent, ctx, from = 1)) else null
        }) { if (parent != null && it.path.firstOrNull() == facts.parentField) custom(it, parent, ctx, from = 1) else Tri.UNKNOWN } == Tri.TRUE
    }

    /** [values] gives the values a path can have, null when they are not known: a comparison is decided only when they all agree. */
    private fun eval(node: Node, ctx: EvalContext, values: (PathOperand) -> Set<Any?>?, custom: (CustomPredicate) -> Tri): Tri = when (node) {
        is And -> {
            var result = Tri.TRUE
            for (item in node.items) {
                when (eval(item, ctx, values, custom)) {
                    Tri.FALSE -> return Tri.FALSE
                    Tri.UNKNOWN -> result = Tri.UNKNOWN
                    Tri.TRUE -> Unit
                }
            }
            result
        }
        is Or -> {
            var result = Tri.FALSE
            for (item in node.items) {
                when (eval(item, ctx, values, custom)) {
                    Tri.TRUE -> return Tri.TRUE
                    Tri.UNKNOWN -> result = Tri.UNKNOWN
                    Tri.FALSE -> Unit
                }
            }
            result
        }
        is Not -> !eval(node.item, ctx, values, custom)
        is IsNull -> agreed(values(node.path)) { Tri.of((it == null) != node.negated) }
        is In -> {
            val allowed = node.values.map(::literal)
            agreed(values(node.path)) { v -> if (v == null) Tri.UNKNOWN else if (allowed.any { equal(v, it) }) Tri.TRUE else if (null in allowed) Tri.UNKNOWN else Tri.FALSE }
        }
        is Cmp -> {
            val right = operand(node.right, ctx, values)
            agreed(operand(node.left, ctx, values)) { l -> agreed(right) { r -> if (l == null || r == null) Tri.UNKNOWN else Tri.of(compare(node.op, l, r)) } }
        }
        is CustomPredicate -> custom(node)
    }

    private fun agreed(values: Set<Any?>?, test: (Any?) -> Tri): Tri = values.orEmpty().map(test).distinct().singleOrNull() ?: Tri.UNKNOWN

    private fun operand(o: Operand, ctx: EvalContext, values: (PathOperand) -> Set<Any?>?): Set<Any?>? = when (o) {
        is PathOperand -> values(o)
        is LiteralOperand -> setOf(literal(o))
        is VarOperand -> when (o.variable) {
            Variable.CURRENT_ACCOUNT_ID -> setOf(ctx.accountId)
            Variable.NOW -> setOf(ctx.now)
        }
    }

    private fun custom(node: CustomPredicate, entity: Any, ctx: EvalContext, from: Int = 0): Tri {
        var target = entity
        for (i in from until node.path.size) target = ctx.accessor.read(node.owners[i], target, node.path[i]) ?: return Tri.UNKNOWN
        return Tri.of(ctx.predicates.get(node.entity, node.name).matches(target, ctx.principal, ctx.now))
    }

    /** The value at the end of a path; null when anything on the way is missing. [entity] is the record that has the segment [from]. */
    private fun value(path: PathOperand, entity: Any, ctx: EvalContext, from: Int = 0): Any? {
        var current: Any = entity
        for (i in from until path.segments.lastIndex) current = ctx.accessor.read(path.owners[i], current, path.segments[i]) ?: return null
        val last = path.segments.last()
        val value = if (last == "id") ctx.accessor.idOf(current) else ctx.accessor.read(path.owners.last(), current, last)
        return if (value is Enum<*>) value.name else value
    }

    private fun literal(l: LiteralOperand): Any? = when (l.type) {
        ValueType.ID -> (l.value as String?)?.let(UUID::fromString)
        ValueType.INSTANT -> (l.value as String?)?.let(Instant::parse)
        ValueType.DURATION -> (l.value as String?)?.let(Duration::parse)
        else -> l.value
    }

    private fun equal(a: Any, b: Any?): Boolean = when {
        b == null -> false
        a is Number && b is Number -> toBigDecimal(a).compareTo(toBigDecimal(b)) == 0
        else -> a == b
    }

    private fun toBigDecimal(n: Number) = if (n is Double || n is Float) java.math.BigDecimal(n.toDouble()) else java.math.BigDecimal(n.toLong())

    @Suppress("UNCHECKED_CAST")
    private fun compare(op: CmpOp, a: Any, b: Any): Boolean {
        if (op == CmpOp.EQ) return equal(a, b)
        if (op == CmpOp.NE) return !equal(a, b)
        val c = if (a is Number && b is Number) toBigDecimal(a).compareTo(toBigDecimal(b)) else (a as Comparable<Any>).compareTo(b)
        return when (op) {
            CmpOp.LT -> c < 0
            CmpOp.LE -> c <= 0
            CmpOp.GT -> c > 0
            CmpOp.GE -> c >= 0
            else -> error(op)
        }
    }
}
