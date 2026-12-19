package ru.spliterash.core.data.query

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.query.model.*


@SpringBootTest(classes = [QueryApp::class], properties = [QUERY_PROPERTIES])
class JsonValueTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var jdbc: org.springframework.jdbc.core.JdbcTemplate

    @org.junit.jupiter.api.BeforeEach
    fun clean() = jdbc.execute("truncate metric")

    private fun metric(amount: Int, vararg dims: Pair<String, String>) =
        tx.executeWithoutResult { em.persist(Metric().also { it.amount = amount; it.dims = mapOf(*dims) }) }

    @Test
    fun `sum by a JSON measurement groups ak, m4 and a missing key as NULL`() {
        metric(10, "weapon" to "ak"); metric(3, "weapon" to "ak"); metric(5, "weapon" to "m4"); metric(7)

        val sums = tx.execute {
            val cb = em.criteriaBuilder
            val query = cb.createTupleQuery()
            val root = query.from(Metric::class.java)
            val weapon = cb.jsonValue(root.get<Any>("dims"), "$.weapon", String::class.java)
            query.multiselect(weapon, cb.sum(root.get<Int>("amount"))).groupBy(weapon)
            em.createQuery(query).resultList.associate { it.get(0, String::class.java) to it.get(1, Number::class.java).toInt() }
        }!!

        assertThat(sums).containsEntry("ak", 13).containsEntry("m4", 5).containsEntry(null, 7).hasSize(3)
    }

    @Test
    fun `a JSON value can filter and be cast to a number`() {
        tx.executeWithoutResult { em.persist(Metric().also { it.amount = 1; it.dims = mapOf("level" to "42") }) }
        val found = tx.execute {
            val cb = em.criteriaBuilder
            val query = cb.createQuery(Metric::class.java)
            val root = query.from(Metric::class.java)
            query.select(root).where(cb.equal(cb.jsonValue(root.get<Any>("dims"), "$.level", Int::class.javaObjectType), 42))
            em.createQuery(query).resultList.map { it.dims["level"] }
        }
        assertThat(found).containsExactly("42")
    }
}
