package ru.spliterash.core.data.outbox

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.TimeUnit

@SpringBootTest(classes = [OutboxApp::class])
class OutboxAfterCommitTest : OutboxTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var transactions: PlatformTransactionManager
    @Autowired lateinit var outbox: Outbox
    @Autowired lateinit var task: RecordingTask
    @Autowired lateinit var jdbc: JdbcTemplate

    @BeforeEach
    fun clean() {
        jdbc.execute("delete from scheduled_tasks")
        task.reset()
    }

    private fun queued() = jdbc.queryForObject("select count(*) from scheduled_tasks", Int::class.java)!!

    @Test
    fun `a rollback leaves no task and nothing runs`() {
        assertThatThrownBy {
            tx.executeWithoutResult {
                outbox.afterCommit(task, "k1") { Ping(note = "rolled back") }
                error("the case failed")
            }
        }.hasMessage("the case failed")

        assertThat(queued()).isZero()
        assertThat(task.done.await(500, TimeUnit.MILLISECONDS)).isFalse()
        assertThat(task.seen).isEmpty()
    }

    @Test
    fun `outside a transaction and in a read-only one the call is refused and nothing is queued`() {
        assertThatThrownBy { outbox.afterCommit(task, "k2") { Ping() } }.isInstanceOf(IllegalTransactionStateException::class.java)

        val readOnly = TransactionTemplate(transactions).apply { isReadOnly = true }
        assertThatThrownBy { readOnly.executeWithoutResult { outbox.afterCommit(task, "k3") { Ping() } } }
            .isInstanceOf(IllegalTransactionStateException::class.java)

        assertThat(queued()).isZero()
    }

    @Test
    fun `after the commit the task runs at once, far sooner than the polling interval, and sees the committed data`() {
        val parcel = Parcel().also { it.label = "committed" }

        tx.executeWithoutResult {
            em.persist(parcel)
            assertThat(outbox.afterCommit(task, "k4") { Ping(parcel.id, "after commit") }).isTrue()
        }

        assertThat(task.done.await(10, TimeUnit.SECONDS)).describedAs("polling interval is one hour").isTrue()
        assertThat(task.seen).containsExactly("after commit:committed")
    }

    @Test
    fun `the task is not run before the commit`() {
        tx.executeWithoutResult {
            outbox.afterCommit(task, "k5") { Ping(note = "early") }
            assertThat(task.done.await(500, TimeUnit.MILLISECONDS)).isFalse()
        }
        assertThat(task.done.await(10, TimeUnit.SECONDS)).isTrue()
    }
}
