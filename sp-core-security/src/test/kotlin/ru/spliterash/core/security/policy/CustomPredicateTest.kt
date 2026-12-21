package ru.spliterash.core.security.policy

import jakarta.persistence.criteria.AbstractQuery
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Predicate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import ru.spliterash.core.security.principal.SecurityPrincipal
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.UUID

class CustomPredicateTest {
    private val t0 = Instant.parse("2026-01-01T00:00:00Z")

    private val highScore = object : SecurityPredicate<TOwner> {
        override fun toPredicate(root: From<*, *>, query: AbstractQuery<*>, cb: CriteriaBuilder, principal: SecurityPrincipal, now: Instant): Predicate =
            cb.greaterThanOrEqualTo(root.get("score"), 10)

        override fun matches(entity: TOwner, principal: SecurityPrincipal, now: Instant): Boolean = (entity.score ?: 0) >= 10

        override val evaluableWithoutLoading: Boolean get() = true
    }

    private val registry = SecurityPredicateRegistry(listOf(SecurityPredicateRegistration("TOwner", "highScore", highScore)))

    @Test
    fun `AstJson parses pred nodes and Evaluator evaluates direct, chained and null paths`() {
        val mapper = JsonMapper.builder().build()
        val direct = AstJson.node(mapper.readTree("""{"t":"pred","entity":"TOwner","name":"highScore","path":[],"owners":[]}"""))
        val chained = AstJson.node(mapper.readTree("""{"t":"pred","entity":"TOwner","name":"highScore","path":["parent"],"owners":["TOwner"]}"""))

        val high = TOwner().also { it.id = UUID.randomUUID(); it.score = 15 }
        val low = TOwner().also { it.id = UUID.randomUUID(); it.score = 3; it.parent = high }
        val orphan = TOwner().also { it.id = UUID.randomUUID(); it.score = 3; it.parent = null }

        val ctx = EvalContext(null, t0, TAccessor, SecurityPrincipal.ANONYMOUS, registry)
        assertEquals(Tri.TRUE, Evaluator.eval(direct, high, ctx))
        assertEquals(Tri.FALSE, Evaluator.eval(direct, low, ctx))
        assertEquals(Tri.TRUE, Evaluator.eval(chained, low, ctx))
        assertEquals(Tri.UNKNOWN, Evaluator.eval(chained, orphan, ctx))
        assertEquals(Tri.UNKNOWN, Evaluator.eval(Not(chained), orphan, ctx))
    }

    @Test
    fun `registry verification fails fast when a compiled policy references a missing predicate bean`() {
        val policy = CompiledPolicy(
            "h",
            listOf(
                RolePolicy(
                    "r", emptyList(),
                    mapOf("TOwner.read" to Grant.AnyOf(listOf(CustomPredicate("TOwner", "missing", emptyList(), emptyList())))),
                ),
            ),
        )
        assertThrows(IllegalStateException::class.java) { registry.verify(policy) }
    }
}
