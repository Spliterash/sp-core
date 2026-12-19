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
class SearchFunctionTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var jdbc: JdbcTemplate

    @org.junit.jupiter.api.BeforeEach
    fun clean() = jdbc.execute("truncate item")

    private fun search(text: String) = tx.execute {
        val cb = em.criteriaBuilder
        val query = cb.createQuery(Item::class.java)
        val root = query.from(Item::class.java)
        query.select(root).where(cb.search(root.get("title"), text)).orderBy(cb.desc(cb.searchRank(root.get("title"), text)))
        em.createQuery(query).resultList.map { it.title }
    }!!

    private fun insertItem(title: String) = tx.executeWithoutResult { em.persist(Item().also { it.title = title }) }

    @Test
    fun `a typo finds the name and puts it first`() {
        jdbc.execute("create extension if not exists pg_trgm")
        listOf("Dragon Lore", "Desert Eagle", "Glock Fade", "Lore of the Dragons guide", "AK Redline").forEach(::insertItem)

        val found = search("dragn lore")

        assertThat(found.first()).isEqualTo("Dragon Lore")
        assertThat(found).doesNotContain("Glock Fade", "AK Redline")
    }

    @Test
    fun `on a big table the trigram index is used`() {
        jdbc.execute("create extension if not exists pg_trgm")
        jdbc.execute(
            "insert into item(id, version, created_at, updated_at, title) " +
                "select gen_random_uuid(), 0, now(), now(), md5(g::text) || ' ' || md5((g * 7)::text) from generate_series(1, 100000) g",
        )
        insertItem("Needle Dragon Lore")
        jdbc.execute("create index item_title_trgm_idx on item using gin (title gin_trgm_ops)")
        jdbc.execute("analyze item")

        val (found, sql) = SqlLog.during { search("dragn lore") }

        assertThat(found).contains("Needle Dragon Lore")
        val statement = sql.single { it.contains("operator(public.%>)") }
        val parameters = if (statement.contains('?')) arrayOf<Any>("dragn lore") else emptyArray()
        val plan = jdbc.queryForList("explain $statement", String::class.java, *parameters).joinToString("\n")
        assertThat(plan).contains("item_title_trgm_idx")
    }
}
