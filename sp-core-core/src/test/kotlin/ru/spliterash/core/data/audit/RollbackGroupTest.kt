package ru.spliterash.core.data.audit

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import ru.spliterash.core.annotations.HasReferencesException
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.VersionConflictException
import ru.spliterash.core.data.audit.model.Doc
import ru.spliterash.core.data.audit.model.Person
import ru.spliterash.core.data.audit.model.Pin
import ru.spliterash.core.data.concurrency.MutationTransaction
import java.util.UUID

@SpringBootTest(classes = [AuditApp::class])
class RollbackGroupTest : AuditTest() {
    @Autowired lateinit var restore: HistoryRestore

    private val group = UUID.randomUUID()
    private lateinit var a: Doc
    private lateinit var b: Doc
    private lateinit var created: Doc

    /** A and B exist before the group; the group changes both and creates one record. */
    private fun runGroup() {
        a = newDoc("a", price = 1)
        b = newDoc("b", price = 1)
        ChangeGroup.run(group) {
            change(a.id) { it.price = 10 }
            change(b.id) { it.title = "b changed" }
            created = newDoc("created", price = 5)
        }
    }

    private fun price(id: UUID) = jdbc.queryForObject("select price from doc where id = ?", Int::class.java, id)!!

    private fun docCount() = jdbc.queryForObject("select count(*) from doc", Int::class.java)!!

    @Test
    fun `a rollback without conflicts undoes the group in one new revision`() {
        runGroup()
        val before = revisionCount()

        restore.rollbackGroup(group)

        assertThat(price(a.id)).isEqualTo(1)
        assertThat(jdbc.queryForObject("select title from doc where id = ?", String::class.java, b.id)).isEqualTo("b")
        assertThat(docCount()).isEqualTo(2)
        assertThat(revisionCount()).isEqualTo(before + 1)
        val last = jdbc.queryForMap("select change_group_id from history.revinfo order by rev desc limit 1")
        assertThat(last["change_group_id"]).isNotEqualTo(group)
    }

    @Test
    fun `a record changed after the group is a conflict and nothing is rolled back`() {
        runGroup()
        change(a.id) { it.price = 99 }

        assertThatThrownBy { restore.rollbackGroup(group) }.isInstanceOfSatisfying(VersionConflictException::class.java) {
            assertThat(it.id).isEqualTo(a.id)
            assertThat(it.currentVersion).isEqualTo(2)
        }

        assertThat(price(a.id)).isEqualTo(99)
        assertThat(jdbc.queryForObject("select title from doc where id = ?", String::class.java, b.id)).isEqualTo("b changed")
        assertThat(docCount()).isEqualTo(3)
    }

    @Test
    fun `a new reference to a created record blocks the rollback and nothing is rolled back`() {
        runGroup()
        val pin = Pin().also { it.doc = created }.also { p -> tx.executeWithoutResult { em.persist(p) } }

        assertThatThrownBy { restore.rollbackGroup(group) }.isInstanceOfSatisfying(HasReferencesException::class.java) {
            assertThat(it.type).isEqualTo("Doc")
            assertThat(it.id).isEqualTo(created.id)
            assertThat(it.references.map { r -> r.id }).containsExactly(pin.id)
        }

        assertThat(price(a.id)).isEqualTo(10)
        assertThat(docCount()).isEqualTo(3)
        assertThat(tx.execute { 1 }).isEqualTo(1)
    }

    @Test
    fun `a deleted record is created again by the rollback`() {
        val doc = newDoc("deleted by the group", price = 3)
        ChangeGroup.run(group) { tx.executeWithoutResult { em.remove(em.find(Doc::class.java, doc.id)) } }

        restore.rollbackGroup(group)

        assertThat(jdbc.queryForMap("select id, price from doc")).containsEntry("id", doc.id).containsEntry("price", 3)
    }

    @Test
    fun `an unknown group is a validation failure`() {
        assertThatThrownBy { restore.rollbackGroup(UUID.randomUUID()) }.isInstanceOf(ValidationFailedException::class.java)
    }

    @Test
    fun `a record older than its history is not deleted by the rollback`() {
        val doc = newDoc("imported", price = 3)
        jdbc.update("delete from history.doc_aud where id = ?", doc.id)
        ChangeGroup.run(group) { change(doc.id) { it.price = 10 } }

        assertThatThrownBy { restore.rollbackGroup(group) }.isInstanceOf(ValidationFailedException::class.java)

        assertThat(price(doc.id)).isEqualTo(10)
    }
}
