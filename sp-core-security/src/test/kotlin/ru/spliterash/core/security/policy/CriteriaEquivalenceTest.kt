package ru.spliterash.core.security.policy

import jakarta.persistence.EntityManager
import jakarta.persistence.criteria.AbstractQuery
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Predicate
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.SessionFactory
import org.hibernate.cfg.Configuration
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import ru.spliterash.core.security.policy.C.bool
import ru.spliterash.core.security.policy.C.cmp
import ru.spliterash.core.security.policy.C.enum
import ru.spliterash.core.security.policy.C.int
import ru.spliterash.core.security.policy.C.me
import ru.spliterash.core.security.policy.C.now
import ru.spliterash.core.security.policy.C.path
import ru.spliterash.core.security.policy.C.str
import ru.spliterash.core.security.principal.SecurityPrincipal
import ru.spliterash.core.test.PostgresServer
import ru.spliterash.core.test.SqlCapture
import ru.spliterash.core.test.SqlCaptureInspector
import java.time.Instant
import java.util.UUID

/**
 * The same condition decides in SQL (the Criteria predicate) and in memory (the evaluator): for every condition, caller and
 * row, including the rows with nulls and without a reference, the two answers are the same.
 */
class CriteriaEquivalenceTest {
    private val clockNow = Instant.parse("2026-06-01T00:00:00Z")

    private fun inState(vararg names: String) = In(path("state", type = ValueType.ENUM), names.map { enum(it) })

    private val registry = SecurityPredicateRegistry(listOf(SecurityPredicateRegistration("TOwner", "highScore", object : SecurityPredicate<TOwner> {
        override fun toPredicate(root: From<*, *>, query: AbstractQuery<*>, cb: CriteriaBuilder, principal: SecurityPrincipal, now: Instant): Predicate =
            cb.greaterThanOrEqualTo(cb.coalesce(root.get("score"), 0), 3)

        override fun matches(entity: TOwner, principal: SecurityPrincipal, now: Instant): Boolean = (entity.score ?: 0) >= 3
    })))

    private fun highScore(vararg path: String) = CustomPredicate("TOwner", "highScore", path.toList(), path.map { "TOwner" })

    private val conditions: Map<String, Node> = linkedMapOf(
        "highScore" to highScore(),
        "not highScore" to Not(highScore()),
        "parent.highScore" to highScore("parent"),
        "not parent.highScore" to Not(highScore("parent")),
        "not (parent.highScore or name == 'a')" to Not(Or(listOf(highScore("parent"), cmp(CmpOp.EQ, path("name"), str("a"))))),
        "name == 'a'" to cmp(CmpOp.EQ, path("name"), str("a")),
        "name != 'a'" to cmp(CmpOp.NE, path("name"), str("a")),
        "name < 'b'" to cmp(CmpOp.LT, path("name"), str("b")),
        "name >= 'b'" to cmp(CmpOp.GE, path("name"), str("b")),
        "score > 1" to cmp(CmpOp.GT, path("score", type = ValueType.INT), int(1)),
        "score <= 2" to cmp(CmpOp.LE, path("score", type = ValueType.INT), int(2)),
        "active == true" to cmp(CmpOp.EQ, path("active", type = ValueType.BOOLEAN), bool(true)),
        "not (active == true)" to Not(cmp(CmpOp.EQ, path("active", type = ValueType.BOOLEAN), bool(true))),
        "name is null" to IsNull(path("name"), false),
        "name is not null" to IsNull(path("name"), true),
        "state in" to inState("NEW", "BANNED"),
        "not (state in)" to Not(inState("NEW", "BANNED")),
        "state == ACTIVE" to cmp(CmpOp.EQ, path("state", type = ValueType.ENUM), enum("ACTIVE")),
        "born < now" to cmp(CmpOp.LT, path("born", type = ValueType.INSTANT), now),
        "born > now" to cmp(CmpOp.GT, path("born", type = ValueType.INSTANT), now),
        "parent.name == 'a'" to cmp(CmpOp.EQ, path("parent", "name"), str("a")),
        "not (parent.name == 'a')" to Not(cmp(CmpOp.EQ, path("parent", "name"), str("a"))),
        "parent.name is null" to IsNull(path("parent", "name"), false),
        "parent.parent.score > 1" to cmp(CmpOp.GT, path("parent", "parent", "score", type = ValueType.INT), int(1)),
        "parent.id == me" to cmp(CmpOp.EQ, path("parent", "id", type = ValueType.ID), me),
        "id == me" to cmp(CmpOp.EQ, path("id", type = ValueType.ID), me),
        "not (parent.id == me)" to Not(cmp(CmpOp.EQ, path("parent", "id", type = ValueType.ID), me)),
        "parent.id is null" to IsNull(path("parent", "id", type = ValueType.ID), false),
        "a and b" to And(listOf(cmp(CmpOp.EQ, path("name"), str("a")), cmp(CmpOp.GT, path("score", type = ValueType.INT), int(1)))),
        "a or b" to Or(listOf(cmp(CmpOp.EQ, path("name"), str("a")), cmp(CmpOp.GT, path("score", type = ValueType.INT), int(1)))),
        "not (a or b)" to Not(Or(listOf(cmp(CmpOp.EQ, path("name"), str("a")), cmp(CmpOp.GT, path("score", type = ValueType.INT), int(1))))),
        "parent.name == 'a' or parent.id == me" to Or(listOf(cmp(CmpOp.EQ, path("parent", "name"), str("a")), cmp(CmpOp.EQ, path("parent", "id", type = ValueType.ID), me))),
    )

    @Test
    fun `every condition selects the same rows in SQL and in memory`() {
        val ids = seed()
        for (caller in listOf<UUID?>(null, ids.first(), UUID.randomUUID())) {
            for ((label, node) in conditions) {
                val (sql, memory) = sessions.openSession().use { s ->
                    val rows = s.createQuery("from TOwner", TOwner::class.java).resultList
                    val ctx = EvalContext(caller, clockNow, TAccessor, predicates = registry)
                    sqlIds(s, node, caller) to rows.filter { Evaluator.allows(node, it, ctx) }.map { it.id }.toSet()
                }
                assertThat(sql).describedAs("%s as %s", label, caller).isEqualTo(memory)
            }
        }
    }

    @Test
    fun `a decision for one row is the same in the where of an id lookup`() {
        val ids = seed()
        val node = conditions.getValue("not (parent.name == 'a')")
        sessions.openSession().use { s ->
            val ctx = EvalContext(null, clockNow, TAccessor)
            for (id in ids) {
                val entity = s.find(TOwner::class.java, id)
                val cb = s.criteriaBuilder
                val q = cb.createQuery(Long::class.javaObjectType)
                val root = q.from(TOwner::class.java)
                q.select(cb.count(root)).where(cb.equal(root.get<UUID>("id"), id), CriteriaCompiler(cb, root, null, clockNow).compile(node))
                assertThat(s.createQuery(q).singleResult == 1L).isEqualTo(Evaluator.allows(node, entity, ctx))
            }
        }
    }

    @Test
    fun `the id of a reference needs no join, a field of a reference joins once, and values are bound`() {
        seed()
        val (_, byId) = SqlCapture.capture { sessions.openSession().use { sqlIds(it, conditions.getValue("parent.id == me"), UUID.randomUUID()) } }
        assertThat(byId.single().lowercase()).doesNotContain("join").contains("parent_id")
        val (_, byName) = SqlCapture.capture { sessions.openSession().use { sqlIds(it, conditions.getValue("parent.name == 'a' or parent.id == me"), UUID.randomUUID()) } }
        assertThat(Regex("left join").findAll(byName.single().lowercase()).count()).isEqualTo(1)
        assertThat(byName.single()).doesNotContain("'a'")
    }

    private fun sqlIds(s: org.hibernate.Session, node: Node, caller: UUID?): Set<UUID> {
        val cb: CriteriaBuilder = s.criteriaBuilder
        val q = cb.createQuery(UUID::class.java)
        val root = q.from(TOwner::class.java)
        q.select(root.get("id")).where(CriteriaCompiler(cb, root, caller, clockNow, query = q, predicates = registry).compile(node))
        return s.createQuery(q).resultList.toSet()
    }

    /** Rows with every combination of null and set values; returns the ids, the first of which is the caller. */
    private fun seed(): List<UUID> {
        sessions.inTransaction { s ->
            s.createMutationQuery("delete from TOwner where parent is not null").executeUpdate()
            s.createMutationQuery("delete from TOwner").executeUpdate()
        }
        val ids = ArrayList<UUID>()
        sessions.inTransaction { s ->
            val roots = ArrayList<TOwner>()
            fun make(name: String?, score: Int?, active: Boolean?, state: TState?, born: Instant?, parent: TOwner?): TOwner =
                TOwner().also { o ->
                    o.id = UUID.randomUUID(); o.name = name; o.score = score; o.active = active; o.state = state; o.born = born; o.parent = parent
                    s.persist(o); ids += o.id
                }
            roots += make("a", 3, true, TState.NEW, clockNow.minusSeconds(60), null)
            roots += make("b", 1, false, TState.BANNED, clockNow.plusSeconds(60), null)
            roots += make(null, null, null, null, null, null)
            for (p in roots + listOf<TOwner?>(null)) {
                make("a", 2, true, TState.ACTIVE, clockNow.minusSeconds(1), p)
                make("c", null, false, null, null, p)
                make(null, 5, null, TState.NEW, clockNow.plusSeconds(1), p)
            }
            val child = make("a", 9, true, TState.NEW, clockNow, roots[0])
            make("d", 0, true, TState.NEW, clockNow, child)
        }
        return ids
    }

    companion object {
        lateinit var sessions: SessionFactory

        @JvmStatic
        @BeforeAll
        fun start() {
            val url = PostgresServer.newDatabase()
            sessions = Configuration()
                .addAnnotatedClass(TOwner::class.java)
                .setProperty("hibernate.connection.url", url)
                .setProperty("hibernate.connection.username", PostgresServer.container.username)
                .setProperty("hibernate.connection.password", PostgresServer.container.password)
                .setProperty("hibernate.hbm2ddl.auto", "create-drop")
                .setProperty("hibernate.session_factory.statement_inspector", SqlCaptureInspector::class.java.name)
                .buildSessionFactory()
        }

        @JvmStatic
        @AfterAll
        fun stop() = sessions.close()
    }
}
