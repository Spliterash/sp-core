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
class AbortedTxTest : AuditTest() {
    @Autowired lateinit var mutations: MutationTransaction

    @Test
    fun `a delete blocked by a reference is HasReferences, and the thread can run a new transaction at once`() {
        val doc = newDoc("blocked")
        val pin = Pin().also { it.doc = doc }.also { p -> tx.executeWithoutResult { em.persist(p) } }

        assertThatThrownBy { mutations.run { em.remove(em.find(Doc::class.java, doc.id)) } }
            .isInstanceOfSatisfying(HasReferencesException::class.java) {
                assertThat(it.type).isEqualTo("Doc")
                assertThat(it.id).isEqualTo(doc.id)
                assertThat(it.references.map { r -> Triple(r.type, r.id, r.attribute) }).containsExactly(Triple("Pin", pin.id, "doc"))
            }

        // The same thread, straight away: no "current transaction is aborted".
        assertThat(tx.execute { em.createQuery("select count(d) from Doc d", Long::class.javaObjectType).singleResult }).isEqualTo(1L)
        tx.executeWithoutResult { em.remove(em.find(Pin::class.java, pin.id)) }
        mutations.run { em.remove(em.find(Doc::class.java, doc.id)) }
        assertThat(jdbc.queryForObject("select count(*) from doc", Int::class.java)).isZero()
    }
}
