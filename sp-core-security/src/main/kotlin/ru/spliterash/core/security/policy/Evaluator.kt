package ru.spliterash.core.security.policy

import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Three-valued logic of SQL: a condition that is not TRUE denies. */
enum class Tri {
    TRUE, FALSE, UNKNOWN;

    operator fun not(): Tri = when (this) { TRUE -> FALSE; FALSE -> TRUE; UNKNOWN -> UNKNOWN }

    companion object {
        fun of(b: Boolean) = if (b) TRUE else FALSE
    }
}

/**
 * Reads values of entities for the in-memory evaluator. The implementation comes from the generated model (no reflection);
 * [idOf] must not initialise a Hibernate proxy.
 */
interface EntityAccessor {
    /** The value of [field] of [entity], which has the GraphQL type [type]; a reference is returned as it is (a proxy stays one). */
    fun read(type: String, entity: Any, field: String): Any?

    /** The id of an entity or of an uninitialised proxy. */
    fun idOf(entity: Any): UUID?
}

/** What the evaluation of a condition needs besides the entity. */
class EvalContext(val accountId: UUID?, val now: Instant, val accessor: EntityAccessor)

/** Evaluates a condition on one entity in memory, with the semantics of the SQL the same condition is compiled to. */
object Evaluator {
    fun allows(node: Node, entity: Any, ctx: EvalContext): Boolean = eval(node, entity, ctx) == Tri.TRUE

    fun eval(node: Node, entity: Any, ctx: EvalContext): Tri = when (node) {
        is And -> {
            var result = Tri.TRUE
            for (item in node.items) {
                when (eval(item, entity, ctx)) {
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
                when (eval(item, entity, ctx)) {
                    Tri.TRUE -> return Tri.TRUE
                    Tri.UNKNOWN -> result = Tri.UNKNOWN
                    Tri.FALSE -> Unit
                }
            }
            result
        }
        is Not -> !eval(node.item, entity, ctx)
        is IsNull -> Tri.of((value(node.path, entity, ctx) == null) != node.negated)
        is In -> {
            val v = value(node.path, entity, ctx)
            if (v == null) Tri.UNKNOWN else Tri.of(node.values.any { equal(v, literal(it)) })
        }
        is Cmp -> {
            val l = operand(node.left, entity, ctx)
            val r = operand(node.right, entity, ctx)
            if (l == null || r == null) Tri.UNKNOWN else Tri.of(compare(node.op, l, r))
        }
    }

    private fun operand(o: Operand, entity: Any, ctx: EvalContext): Any? = when (o) {
        is PathOperand -> value(o, entity, ctx)
        is LiteralOperand -> literal(o)
        is VarOperand -> when (o.variable) {
            Variable.CURRENT_ACCOUNT_ID -> ctx.accountId
            Variable.NOW -> ctx.now
        }
    }

    /** The value at the end of a path; null when anything on the way is missing. */
    private fun value(path: PathOperand, entity: Any, ctx: EvalContext): Any? {
        var current: Any = entity
        for (i in 0 until path.segments.lastIndex) current = ctx.accessor.read(path.owners[i], current, path.segments[i]) ?: return null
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
