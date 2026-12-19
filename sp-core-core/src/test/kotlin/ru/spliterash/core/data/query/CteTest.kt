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
class CteTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var windows: WindowQueries

    @Test
    fun `a window number filtered in a CTE equals the reference SQL`() {
        val folders = (1..3).map { n -> Folder().also { it.name = "f$n" }.also { f -> tx.executeWithoutResult { em.persist(f) } } }
        folders.forEachIndexed { i, folder ->
            repeat(5 + i) { n -> tx.executeWithoutResult { em.persist(Note().also { it.title = "n$i-$n"; it.folder = folder }) } }
        }
        val ids = folders.map { it.id }

        val (viaCte, sql) = SqlLog.during {
            tx.execute { windows.firstPerParent(Note::class.java, "folder", ids, "createdAt", 3, source = WindowQueries.Source.CTE) }!!
        }
        val viaDerived = tx.execute { windows.firstPerParent(Note::class.java, "folder", ids, "createdAt", 3) }!!

        val reference = jdbc.queryForList(
            "select id, folder_id from (select id, folder_id, row_number() over (partition by folder_id order by created_at, id) rn " +
                "from note where folder_id in (${ids.joinToString { "'$it'" }})) t where rn <= 3 order by folder_id, rn",
        ).groupBy({ it["folder_id"] as java.util.UUID }, { it["id"] as java.util.UUID })

        assertThat(sql.single { it.startsWith("with", ignoreCase = true) }).containsIgnoringCase("row_number")
        assertThat(viaCte.mapValues { (_, notes) -> notes.map { it.id } }).isEqualTo(reference)
        assertThat(viaDerived.mapValues { (_, notes) -> notes.map { it.id } }).isEqualTo(reference)
    }
}
