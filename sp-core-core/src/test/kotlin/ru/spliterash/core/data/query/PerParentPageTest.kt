package ru.spliterash.core.data.query

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.query.model.Folder
import ru.spliterash.core.data.query.model.Note
import ru.spliterash.core.test.MutableClock
import java.time.Duration
import java.util.UUID

@SpringBootTest(classes = [QueryApp::class], properties = [QUERY_PROPERTIES])
class PerParentPageTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var windows: WindowQueries
    @Autowired lateinit var clock: MutableClock

    private fun folderWithNotes(name: String, notes: Int): Folder {
        val folder = Folder().also { it.name = name }
        tx.executeWithoutResult { em.persist(folder) }
        repeat(notes) { n ->
            clock.advance(Duration.ofMinutes(1))
            tx.executeWithoutResult { em.persist(Note().also { it.title = "$name-$n"; it.folder = folder }) }
        }
        return folder
    }

    @Test
    fun `the first two of five children of three parents come back in one statement`() {
        val folders = listOf(folderWithNotes("a", 5), folderWithNotes("b", 5), folderWithNotes("c", 5))

        val (page, sql) = SqlLog.during {
            tx.execute { windows.firstPerParent(Note::class.java, "folder", folders.map { it.id }, "createdAt", 2).mapValues { (_, v) -> v.map { it.title } } }!!
        }

        assertThat(sql.filter { it.contains("select", ignoreCase = true) }).hasSize(1)
        assertThat(page.values.sumOf { it.size }).isEqualTo(6)
        assertThat(page[folders[0].id]).containsExactly("a-0", "a-1")
        assertThat(page[folders[1].id]).containsExactly("b-0", "b-1")
        assertThat(page[folders[2].id]).containsExactly("c-0", "c-1")
    }

    @Test
    fun `the last children first and a parent without children is an empty list`() {
        val full = folderWithNotes("full", 3)
        val bare = folderWithNotes("bare", 0)
        val page = tx.execute {
            windows.firstPerParent(Note::class.java, "folder", listOf(full.id, bare.id, UUID.randomUUID()), "createdAt", 2, descending = true)
                .mapValues { (_, v) -> v.map { it.title } }
        }!!
        assertThat(page[full.id]).containsExactly("full-2", "full-1")
        assertThat(page[bare.id]).isEmpty()
        assertThat(page).hasSize(3)
    }

    @Test
    fun `counts of 5, 0 and 2 children come back in one grouped statement`() {
        val five = folderWithNotes("five", 5)
        val none = folderWithNotes("none", 0)
        val two = folderWithNotes("two", 2)

        val (counts, sql) = SqlLog.during {
            tx.execute { windows.countPerParent(Note::class.java, "folder", listOf(five.id, none.id, two.id)) }!!
        }

        assertThat(sql.filter { it.contains("select", ignoreCase = true) }).hasSize(1)
        assertThat(sql.single()).containsIgnoringCase("group by")
        assertThat(counts).containsEntry(five.id, 5L).containsEntry(none.id, 0L).containsEntry(two.id, 2L)
    }

    @Test
    fun `no parents is an empty answer without a query`() {
        val (page, sql) = SqlLog.during { windows.firstPerParent(Note::class.java, "folder", emptyList(), "createdAt", 2) }
        assertThat(page).isEmpty()
        assertThat(sql).isEmpty()
    }
}
