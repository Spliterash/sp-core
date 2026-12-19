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
class HistoryReaderTest : AuditTest() {
    @Autowired lateinit var history: HistoryReader

    @Test
    fun `a record with three changes has four revisions, the newest first, with their changed fields`() {
        val author = UUID.randomUUID()
        actor.author = author
        val doc = newDoc("a", price = 1)
        change(doc.id) { it.price = 2 }
        change(doc.id) { it.title = "b" }
        change(doc.id) { it.price = 3; it.title = "c" }

        val entries = history.history(Doc::class.java, doc.id)

        assertThat(entries).hasSize(4)
        assertThat(entries.map { it.kind }).containsExactly(RevisionKind.UPDATED, RevisionKind.UPDATED, RevisionKind.UPDATED, RevisionKind.CREATED)
        assertThat(entries.map { it.version }).containsExactly(3, 2, 1, 0)
        assertThat(entries.map { it.changedFields }).containsExactly(setOf("price", "title"), setOf("title"), setOf("price"), emptySet())
        assertThat(entries.map { it.snapshot.price }).containsExactly(3, 2, 2, 1)
        assertThat(entries).allSatisfy { assertThat(it.authorId).isEqualTo(author) }
        assertThat(entries.map { it.revision }).isSortedAccordingTo(Comparator.reverseOrder())
    }

    @Test
    fun `paging walks through the history and the deletion is the newest entry with the last state`() {
        val doc = newDoc("x", price = 5)
        change(doc.id) { it.price = 6 }
        tx.executeWithoutResult { em.remove(em.find(Doc::class.java, doc.id)) }

        val first = history.history(Doc::class.java, doc.id, offset = 0, limit = 2)
        val second = history.history(Doc::class.java, doc.id, offset = 2, limit = 2)

        assertThat(first.map { it.kind }).containsExactly(RevisionKind.DELETED, RevisionKind.UPDATED)
        assertThat(first.first().snapshot.price).isEqualTo(6)
        assertThat(second.map { it.kind }).containsExactly(RevisionKind.CREATED)
    }
}
