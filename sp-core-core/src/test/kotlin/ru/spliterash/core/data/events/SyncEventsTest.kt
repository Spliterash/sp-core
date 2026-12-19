package ru.spliterash.core.data.events

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.events.model.Tag

@SpringBootTest(classes = [EventsApp::class], properties = ["db-scheduler.enabled=false"])
class SyncEventsTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var events: EntityEvents
    @Autowired lateinit var listener: TagListener
    @Autowired lateinit var jdbc: JdbcTemplate

    @BeforeEach
    fun clean() {
        jdbc.execute("truncate tag")
        listener.created.clear()
        listener.updated.clear()
        listener.failOnCreate = false
    }

    private fun create(name: String) = tx.execute { events.created(Tag().also { it.name = name }.also(em::persist)) }!!

    @Test
    fun `the exception of a listener rolls the creation back`() {
        listener.failOnCreate = true

        assertThatThrownBy { create("doomed") }.hasMessage("listener failed")

        assertThat(listener.created).containsExactly("doomed")
        assertThat(jdbc.queryForObject("select count(*) from tag", Int::class.java)).isZero()
    }

    @Test
    fun `the update event carries the old and the new value`() {
        val tag = create("a")

        tx.executeWithoutResult { events.updated(em.find(Tag::class.java, tag.id)) { it.name = "b" } }

        assertThat(listener.updated).containsExactly("a" to "b")
        assertThat(jdbc.queryForObject("select name from tag", String::class.java)).isEqualTo("b")
    }

    @Test
    fun `the snapshot is detached from the entity that changes afterwards`() {
        val tag = create("x")
        tx.executeWithoutResult {
            val managed = em.find(Tag::class.java, tag.id)
            val before = events.snapshot(managed)
            managed.name = "y"
            assertThat(before.name).isEqualTo("x")
            assertThat(before.id).isEqualTo(tag.id)
            assertThat(em.contains(before)).isFalse()
        }
    }

    @Test
    fun `a listener of another entity type is not called`() {
        tx.executeWithoutResult { events.created(ru.spliterash.core.data.events.model.Note().also { it.text = "n" }) }
        assertThat(listener.created).isEmpty()
    }
}
