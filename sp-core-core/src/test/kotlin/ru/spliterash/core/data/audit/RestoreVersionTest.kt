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
class RestoreVersionTest : AuditTest() {
    @Autowired lateinit var restore: HistoryRestore
    @Autowired lateinit var history: HistoryReader

    private fun versionOf(id: UUID) = jdbc.queryForObject("select version from doc where id = ?", Int::class.java, id)!!

    /** Version 5 with the price 100 in revision [target]. */
    private fun docAtVersionFive(): Pair<Doc, Long> {
        val doc = newDoc("d", price = 1)
        change(doc.id) { it.price = 100 }
        val target = history.history(Doc::class.java, doc.id).first().revision
        repeat(4) { n -> change(doc.id) { it.price = 200 + n } }
        assertThat(versionOf(doc.id)).isEqualTo(5)
        return doc to target
    }

    @Test
    fun `restoring applies the old price as a normal change with a new revision`() {
        val (doc, target) = docAtVersionFive()
        val before = revisionCount()

        restore.restoreVersion(Doc::class.java, doc.id, target, expectedVersion = 5)

        assertThat(jdbc.queryForObject("select price from doc where id = ?", Int::class.java, doc.id)).isEqualTo(100)
        assertThat(versionOf(doc.id)).isEqualTo(6)
        assertThat(revisionCount()).isEqualTo(before + 1)
    }

    @Test
    fun `a stale expected version is a conflict and the record does not change`() {
        val (doc, target) = docAtVersionFive()
        change(doc.id) { it.price = 999 }

        assertThatThrownBy { restore.restoreVersion(Doc::class.java, doc.id, target, expectedVersion = 5) }
            .isInstanceOfSatisfying(VersionConflictException::class.java) { assertThat(it.currentVersion).isEqualTo(6) }

        assertThat(jdbc.queryForObject("select price from doc where id = ?", Int::class.java, doc.id)).isEqualTo(999)
    }

    @Test
    fun `a deleted record comes back with the same id`() {
        val doc = newDoc("gone", price = 7)
        val created = history.history(Doc::class.java, doc.id).single().revision
        tx.executeWithoutResult { em.remove(em.find(Doc::class.java, doc.id)) }
        assertThat(jdbc.queryForObject("select count(*) from doc", Int::class.java)).isZero()

        restore.restoreVersion(Doc::class.java, doc.id, created, expectedVersion = null)

        assertThat(jdbc.queryForMap("select id, title, price from doc")).containsEntry("id", doc.id).containsEntry("title", "gone").containsEntry("price", 7)
    }

    @Test
    fun `a snapshot that points to a deleted record is a validation failure on that field`() {
        val owner = Person().also { it.name = "o" }.also { person -> tx.executeWithoutResult { em.persist(person) } }
        val doc = newDoc("owned", owner = owner)
        val created = history.history(Doc::class.java, doc.id).single().revision
        change(doc.id) { it.owner = null; it.title = "orphan" }
        tx.executeWithoutResult { em.remove(em.find(Person::class.java, owner.id)) }

        assertThatThrownBy { restore.restoreVersion(Doc::class.java, doc.id, created, expectedVersion = 1) }
            .isInstanceOfSatisfying(ValidationFailedException::class.java) { assertThat(it.violations.map { v -> v.dotted }).containsExactly("owner") }

        assertThat(jdbc.queryForObject("select title from doc where id = ?", String::class.java, doc.id)).isEqualTo("orphan")
    }

    @Test
    fun `omitting expected version restores an existing record without version check`() {
        val (doc, target) = docAtVersionFive()
        restore.restoreVersion(Doc::class.java, doc.id, target, expectedVersion = null)
        assertThat(jdbc.queryForObject("select price from doc where id = ?", Int::class.java, doc.id)).isEqualTo(100)
        assertThat(versionOf(doc.id)).isEqualTo(6)
    }
}
