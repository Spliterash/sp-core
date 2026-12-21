package ru.spliterash.core.security.policy

import jakarta.persistence.criteria.AbstractQuery
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Predicate
import ru.spliterash.core.security.principal.SecurityPrincipal
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * Compiles a condition to a JPA predicate with the semantics of [Evaluator]: a comparison with NULL is unknown, `not` of
 * unknown stays unknown, so a row the in-memory check denies is not selected either.
 *
 * Paths use LEFT joins (an inner join under `or` or `not` changes the meaning). [joinAt] gives the join of a path of
 * to-one references and is how a query reuses the joins it has already made. The id of a reference (`account.id`) is the
 * foreign key and needs no join. Variables and literals are bound values, so the SQL text is the same for every user.
 */
class CriteriaCompiler(
    private val cb: CriteriaBuilder,
    private val root: From<*, *>,
    private val principalId: UUID?,
    private val now: Instant,
    private val joinAt: (List<String>) -> From<*, *> = DirectJoins(root)::at,
    private val query: AbstractQuery<*>? = null,
    private val principal: SecurityPrincipal = if (principalId == null) SecurityPrincipal.ANONYMOUS else SecurityPrincipal(principalId, null, emptySet()),
    private val predicates: SecurityPredicateRegistry = SecurityPredicateRegistry.EMPTY,
) {
    /** Creates each join once per query. */
    class DirectJoins(private val root: From<*, *>) {
        private val joins = HashMap<List<String>, From<*, *>>()

        fun at(path: List<String>): From<*, *> {
            if (path.isEmpty()) return root
            return joins.getOrPut(path) { at(path.dropLast(1)).join<Any, Any>(path.last(), jakarta.persistence.criteria.JoinType.LEFT) }
        }
    }

    /** A value bound as a parameter, so the SQL text does not depend on the caller. */
    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> bound(value: T): Expression<T> = (cb as org.hibernate.query.criteria.HibernateCriteriaBuilder).value(value) as Expression<T>

    fun compile(node: Node): Predicate = compile(node, false)

    private fun compile(node: Node, negated: Boolean): Predicate = when (node) {
        is And -> cb.and(*node.items.map { compile(it, negated) }.toTypedArray())
        is Or -> cb.or(*node.items.map { compile(it, negated) }.toTypedArray())
        is Not -> cb.not(compile(node.item, true))
        is IsNull -> path(node.path).let { if (node.negated) cb.isNotNull(it) else cb.isNull(it) }
        is In -> {
            val p = path(node.path)
            val in_ = cb.`in`(p)
            node.values.forEach { in_.value(literal(it, p.javaType)) }
            in_
        }
        is Cmp -> compare(node)
        is CustomPredicate -> custom(node, negated)
    }

    private fun custom(node: CustomPredicate, negated: Boolean): Predicate {
        val target = if (node.path.isEmpty()) root else joinAt(node.path)
        val q = query ?: cb.createQuery()
        val p = predicates.get(node.entity, node.name).toPredicate(target, q, cb, principal, now)
        if (node.path.isEmpty()) return p
        val present = cb.isNotNull(target.get<Any>("id"))
        // Under a `not` a missing reference must stay unknown: FALSE would turn into an allowed row.
        return if (negated) cb.isTrue(cb.selectCase<Boolean>().`when`(present, p).otherwise(cb.nullLiteral(Boolean::class.javaObjectType))) else cb.and(present, p)
    }

    @Suppress("UNCHECKED_CAST")
    private fun compare(node: Cmp): Predicate {
        // The type of a literal or variable comes from the other side.
        val hint = (node.left as? PathOperand ?: node.right as? PathOperand)?.let { path(it).javaType }
        val l = expression(node.left, hint)
        val r = expression(node.right, hint)
        return when (node.op) {
            CmpOp.EQ -> cb.equal(l, r)
            CmpOp.NE -> cb.notEqual(l, r)
            CmpOp.LT -> cb.lessThan(l as Expression<Comparable<Any>>, r as Expression<Comparable<Any>>)
            CmpOp.LE -> cb.lessThanOrEqualTo(l as Expression<Comparable<Any>>, r as Expression<Comparable<Any>>)
            CmpOp.GT -> cb.greaterThan(l as Expression<Comparable<Any>>, r as Expression<Comparable<Any>>)
            CmpOp.GE -> cb.greaterThanOrEqualTo(l as Expression<Comparable<Any>>, r as Expression<Comparable<Any>>)
        }
    }

    private fun expression(o: Operand, hint: Class<*>?): Expression<*> = when (o) {
        is PathOperand -> path(o)
        is LiteralOperand -> literal(o, hint)
        is VarOperand -> when (o.variable) {
            Variable.CURRENT_ACCOUNT_ID -> principalId?.let { bound(it) } ?: cb.nullLiteral(UUID::class.java)
            Variable.NOW -> bound(now)
        }
    }

    private fun path(p: PathOperand): Expression<Any> {
        val s = p.segments
        if (s.size == 1) return root.get(s.single())
        // `x.id` is the foreign key of the reference `x`: read it from the owner's row.
        return if (s.last() == "id") joinAt(s.dropLast(2)).get<Any>(s[s.size - 2]).get("id") else joinAt(s.dropLast(1)).get(s.last())
    }

    private fun literal(l: LiteralOperand, hint: Class<*>?): Expression<*> {
        val v = l.value ?: return cb.nullLiteral(hint ?: Any::class.java)
        val converted: Any = when (l.type) {
            ValueType.ENUM -> {
                val type = hint ?: error("an enum literal needs the enum path to compare with")
                @Suppress("UNCHECKED_CAST")
                java.lang.Enum.valueOf(type as Class<out Enum<*>>, v as String)
            }
            ValueType.ID -> UUID.fromString(v as String)
            ValueType.INSTANT -> Instant.parse(v as String)
            ValueType.DURATION -> Duration.parse(v as String)
            ValueType.INT, ValueType.LONG, ValueType.DOUBLE -> number(v as Number, hint)
            else -> v
        }
        return bound(converted)
    }

    private fun number(n: Number, hint: Class<*>?): Number = when (hint) {
        Int::class.javaObjectType, Int::class.javaPrimitiveType -> n.toInt()
        Long::class.javaObjectType, Long::class.javaPrimitiveType -> n.toLong()
        Double::class.javaObjectType, Double::class.javaPrimitiveType -> n.toDouble()
        else -> n
    }
}
