package ru.spliterash.core.security.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import ru.spliterash.core.security.policy.C.cmp
import ru.spliterash.core.security.policy.C.path
import java.time.Instant
import java.util.UUID

class EvaluatorTest {
    private val t0 = Instant.parse("2026-01-01T00:00:00Z")

    private fun owner(name: String? = null, parent: TOwner? = null, score: Int? = null, born: Instant? = null, state: TState? = null, id: UUID = UUID.randomUUID()) =
        TOwner().also { it.id = id; it.name = name; it.parent = parent; it.score = score; it.born = born; it.state = state }

    private fun eval(node: Node, entity: TOwner, account: UUID? = null) = Evaluator.eval(node, entity, EvalContext(account, t0, TAccessor))

    @Test
    fun `a comparison with null is unknown and not of unknown stays unknown`() {
        val e = owner(name = null)
        val eq = cmp(CmpOp.EQ, path("name"), C.str("x"))
        assertEquals(Tri.UNKNOWN, eval(eq, e))
        assertEquals(Tri.UNKNOWN, eval(Not(eq), e))
        assertEquals(Tri.FALSE, eval(And(listOf(eq, cmp(CmpOp.EQ, path("score", type = ValueType.INT), C.int(1)))).let { And(listOf(IsNull(path("name"), true), it)) }, e))
    }

    @Test
    fun `a missing reference under not does not allow`() {
        val e = owner(parent = null)
        val inner = cmp(CmpOp.EQ, path("parent", "name"), C.str("a"))
        assertEquals(Tri.UNKNOWN, eval(inner, e))
        assertEquals(Tri.UNKNOWN, eval(Not(inner), e))
        assertEquals(false, Evaluator.allows(Not(inner), e, EvalContext(null, t0, TAccessor)))
        assertEquals(Tri.TRUE, eval(IsNull(path("parent", "name"), false), e))
    }

    @Test
    fun `the id of a reference is read without loading it, an anonymous caller matches nothing`() {
        val parentId = UUID.randomUUID()
        val e = owner(parent = owner(id = parentId))
        val mine = cmp(CmpOp.EQ, path("parent", "id", type = ValueType.ID), C.me)
        assertEquals(Tri.TRUE, eval(mine, e, parentId))
        assertEquals(Tri.FALSE, eval(mine, e, UUID.randomUUID()))
        assertEquals(Tri.UNKNOWN, eval(mine, e, null))
    }

    @Test
    fun `now comes from the context and enums compare by name`() {
        val e = owner(born = t0.minusSeconds(1), state = TState.BANNED)
        assertEquals(Tri.TRUE, eval(cmp(CmpOp.LT, path("born", type = ValueType.INSTANT), C.now), e))
        assertEquals(Tri.FALSE, eval(cmp(CmpOp.GT, path("born", type = ValueType.INSTANT), C.now), e))
        assertEquals(Tri.TRUE, eval(In(path("state", type = ValueType.ENUM), listOf(C.enum("NEW"), C.enum("BANNED"))), e))
        assertEquals(Tri.FALSE, eval(In(path("state", type = ValueType.ENUM), listOf(C.enum("NEW"))), e))
        assertEquals(Tri.UNKNOWN, eval(In(path("state", type = ValueType.ENUM), listOf(C.enum("NEW"))), owner()))
    }

    @Test
    fun `and or follow Kleene logic`() {
        val unknown = cmp(CmpOp.EQ, path("name"), C.str("x"))
        val e = owner(name = null)
        val yes = IsNull(path("name"), false)
        val no = IsNull(path("name"), true)
        assertEquals(Tri.UNKNOWN, eval(And(listOf(yes, unknown)), e))
        assertEquals(Tri.FALSE, eval(And(listOf(no, unknown)), e))
        assertEquals(Tri.TRUE, eval(Or(listOf(yes, unknown)), e))
        assertEquals(Tri.UNKNOWN, eval(Or(listOf(no, unknown)), e))
    }
}
