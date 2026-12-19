package ru.spliterash.core.data.query

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import jakarta.persistence.Tuple
import jakarta.persistence.criteria.JoinType
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.query.criteria.HibernateCriteriaBuilder
import org.hibernate.query.criteria.JpaJoin
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.query.model.*
import java.util.UUID

/**
 * Spike of the Hibernate 7 Criteria features the GraphQL layer is built on (sp-core-api, design section 9): every query here
 * is built without an HQL string, and the SQL it produces is the one the design shows.
 */
@SpringBootTest(classes = [QueryApp::class], properties = [QUERY_PROPERTIES])
class ApiSpikeTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate

    @Autowired lateinit var dataSource: javax.sql.DataSource
    private val pack = UUID.randomUUID()
    private lateinit var categories: List<SpikeCategory>

    private fun seed() {
        ru.spliterash.core.test.PostgresServer.truncateAll(dataSource)
        categories = (1..3).map { n -> SpikeCategory().also { it.key = "cat$n" } }
        tx.executeWithoutResult { categories.forEach(em::persist) }
        tx.executeWithoutResult {
            categories.forEachIndexed { i, c ->
                repeat(4 + i) { n ->
                    em.persist(SpikeProduct().also {
                        it.name = "p$i-$n"; it.price = (n * 10).toLong(); it.category = c
                        if (i == 1 && n == 0) it.rewards = listOf(SpikeReward(pack, 5))
                    })
                }
            }
        }
    }

    private val builder get() = em.criteriaBuilder as HibernateCriteriaBuilder

    @Test
    fun `window in a CTE joined back to the entity with a fetched to-one, one statement`() {
        seed()
        val ids = categories.map { it.id }
        val (rows, sql) = SqlLog.during {
            tx.execute {
                val cb = builder
                val q = cb.createTupleQuery()
                val inner = cb.createTupleQuery()
                val c = inner.from(SpikeProduct::class.java)
                val parent = c.get<SpikeCategory>("category").get<UUID>("id")
                val rn = cb.rowNumber(cb.createWindow().partitionBy(parent).orderBy(cb.desc(c.get<Long>("price")), cb.desc(c.get<UUID>("id"))))
                inner.multiselect(c.get<UUID>("id").alias("id"), parent.alias("parent"), rn.alias("rn")).where(parent.`in`(ids))
                val ranked = q.from(q.with(inner))
                val p = q.from(SpikeProduct::class.java)
                p.fetch<SpikeProduct, SpikeCategory>("category", JoinType.LEFT)
                q.multiselect(ranked.get<UUID>("parent"), p)
                    .where(cb.equal(p.get<UUID>("id"), ranked.get<UUID>("id")), cb.le(ranked.get<Long>("rn"), 2L))
                    .orderBy(cb.asc(ranked.get<UUID>("parent")), cb.asc(ranked.get<Long>("rn")))
                em.createQuery(q).resultList.map { it.get(0, UUID::class.java) to (it.get(1) as SpikeProduct) }
            }!!
        }
        assertThat(sql).hasSize(1)
        assertThat(sql.single()).containsIgnoringCase("with ").containsIgnoringCase("row_number() over(partition by")
        assertThat(rows.groupBy({ it.first }, { it.second.price })).allSatisfy { _, prices -> assertThat(prices).hasSize(2) }
        assertThat(rows.first().second.category.key).isNotNull()
    }

    @Test
    fun `json_exists with a passing variable, no HQL`() {
        seed()
        val (found, sql) = SqlLog.during {
            tx.execute {
                val cb = builder
                val q = cb.createQuery(Long::class.javaObjectType)
                val root = q.from(SpikeProduct::class.java)
                val exists = cb.jsonExists(root.get<Any>("rewards"), "$[*] ? (@.packId == \$id)").passing("id", cb.literal(pack.toString()))
                q.select(cb.count(root)).where(cb.isTrue(exists))
                em.createQuery(q).singleResult
            }!!
        }
        assertThat(found).isEqualTo(1)
        assertThat(sql.single()).containsIgnoringCase("jsonb_path_exists")
    }

    @Test
    fun `union all of two entity queries with a limit, one statement`() {
        seed()
        val (rows, sql) = SqlLog.during {
            tx.execute {
                val cb = builder
                val a = cb.createTupleQuery()
                val ra = a.from(SpikeCategory::class.java)
                a.multiselect(cb.literal("Category").alias("type"), ra.get<UUID>("id").alias("id"), ra.get<String>("key").alias("title"))
                val b = cb.createTupleQuery()
                val rb = b.from(SpikeProduct::class.java)
                b.multiselect(cb.literal("Product").alias("type"), rb.get<UUID>("id").alias("id"), rb.get<String>("name").alias("title"))
                val union = cb.unionAll<Tuple>(a, b)
                em.createQuery(union).setMaxResults(100).resultList.map { it.get(0, String::class.java) }
            }!!
        }
        assertThat(sql).hasSize(1)
        assertThat(sql.single()).containsIgnoringCase("union all")
        assertThat(rows.count { it == "Category" }).isEqualTo(3)
        assertThat(rows.count { it == "Product" }).isEqualTo(4 + 5 + 6)
    }

    @Test
    fun `a fetch used as the join of a filter and an order gives one join`() {
        seed()
        val (rows, sql) = SqlLog.during {
            tx.execute {
                val cb = builder
                val q = cb.createQuery(SpikeProduct::class.java)
                val root = q.from(SpikeProduct::class.java)
                @Suppress("UNCHECKED_CAST")
                val category = root.fetch<SpikeProduct, SpikeCategory>("category", JoinType.LEFT) as JpaJoin<SpikeProduct, SpikeCategory>
                q.select(root).where(cb.equal(cb.lower(category.get("key")), "cat2")).orderBy(cb.desc(root.get<Long>("price")), cb.desc(root.get<UUID>("id")))
                em.createQuery(q).setMaxResults(3).resultList.also { it.forEach { p -> p.category.key } }
            }!!
        }
        assertThat(sql).hasSize(1)
        assertThat(Regex("join \"spike_category\"").findAll(sql.single().lowercase()).count()).isEqualTo(1)
        assertThat(rows).hasSize(3)
        assertThat(sql.single().lowercase()).contains("fetch first").doesNotContain("offset 0 rows fetch")
    }
}
