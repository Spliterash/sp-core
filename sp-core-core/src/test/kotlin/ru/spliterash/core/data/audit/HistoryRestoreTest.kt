package ru.spliterash.core.data.audit

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.VersionConflictException
import ru.spliterash.core.data.audit.model.Doc
import ru.spliterash.core.data.audit.model.Person
import java.util.UUID

/** What the history gives to the mutations; the mutations themselves are in `ShopRestoreTest` of the example. */
@SpringBootTest(classes = [AuditApp::class])
class HistoryRestoreTest : AuditTest() {
    @Autowired lateinit var restore: HistoryRestore
    @Autowired lateinit var history: HistoryReader

    private val group = UUID.randomUUID()

    private fun steps() = tx.execute { restore.steps(group) }!!.map { it.id to it.kind }

    @Test
    fun `a snapshot that points to a deleted record is a violation on that field`() {
        val owner = Person().also { it.name = "o" }.also { person -> tx.executeWithoutResult { em.persist(person) } }
        val doc = newDoc("owned", owner = owner)
        val created = history.history(Doc::class.java, doc.id).single().revision
        change(doc.id) { it.owner = null }
        tx.executeWithoutResult { em.remove(em.find(Person::class.java, owner.id)) }

        assertThatThrownBy { tx.executeWithoutResult { restore.copy(Doc::class.java, doc.id, created, em.find(Doc::class.java, doc.id)) } }
            .isInstanceOfSatisfying(ValidationFailedException::class.java) { assertThat(it.violations.map { v -> v.dotted }).containsExactly("owner") }
    }

    @Test
    fun `a group is undone from the deleted records to the created ones, a record it made and deleted is left out`() {
        val (changed, deleted) = newDoc("changed") to newDoc("deleted")
        val created = ChangeGroup.run(group) {
            change(changed.id) { it.price = 10 }
            tx.executeWithoutResult { em.remove(em.find(Doc::class.java, deleted.id)) }
            val passing = newDoc("passing")
            tx.executeWithoutResult { em.remove(em.find(Doc::class.java, passing.id)) }
            newDoc("created")
        }

        assertThat(steps()).containsExactly(deleted.id to RevisionKind.DELETED, changed.id to RevisionKind.UPDATED, created.id to RevisionKind.CREATED)
    }

    @Test
    fun `a record changed after the group is a conflict`() {
        val doc = newDoc("a")
        ChangeGroup.run(group) { change(doc.id) { it.price = 10 } }
        change(doc.id) { it.price = 99 }

        assertThatThrownBy { steps() }.isInstanceOfSatisfying(VersionConflictException::class.java) {
            assertThat(it.id).isEqualTo(doc.id)
            assertThat(it.currentVersion).isEqualTo(2)
        }
    }

    @Test
    fun `an unknown group and a record older than its history are violations`() {
        assertThatThrownBy { steps() }.isInstanceOf(ValidationFailedException::class.java)

        val doc = newDoc("imported")
        jdbc.update("delete from history.doc_aud where id = ?", doc.id)
        ChangeGroup.run(group) { change(doc.id) { it.price = 10 } }
        assertThatThrownBy { steps() }.isInstanceOf(ValidationFailedException::class.java).hasMessageContaining("history")
    }
}
