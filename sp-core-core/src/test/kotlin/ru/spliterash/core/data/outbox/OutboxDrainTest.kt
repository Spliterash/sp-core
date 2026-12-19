package ru.spliterash.core.data.outbox

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.test.ScheduledTasks
import java.time.Duration

@SpringBootTest(classes = [OutboxApp::class], properties = ["sp-core.test.outbox-manual=true"])
class OutboxDrainTest : OutboxTest() {
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var outbox: Outbox
    @Autowired lateinit var task: RecordingTask
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var drain: ScheduledTasks

    @BeforeEach
    fun clean() {
        jdbc.execute("delete from scheduled_tasks")
        task.reset()
    }

    @Test
    fun `after the run the task has been executed in the test thread`() {
        tx.executeWithoutResult { outbox.afterCommit(task, "drain") { Ping(note = "sync") } }

        drain.runDue()

        assertThat(task.seen).containsExactly("sync:-")
        assertThat(jdbc.queryForObject("select count(*) from scheduled_tasks", Int::class.java)).isZero()
    }

    @Test
    fun `a task that is not due yet is left alone`() {
        tx.executeWithoutResult { outbox.afterCommit(task, "later", Duration.ofHours(2)) { Ping(note = "later") } }

        drain.runDue()

        assertThat(task.seen).isEmpty()
        assertThat(jdbc.queryForObject("select count(*) from scheduled_tasks", Int::class.java)).isEqualTo(1)
    }

    @Test
    fun `the exception of the task reaches the test`() {
        task.failuresLeft.set(1)
        tx.executeWithoutResult { outbox.afterCommit(task, "boom") { Ping(note = "boom") } }

        assertThatThrownBy { drain.runDue() }.isInstanceOf(IllegalStateException::class.java).hasMessage("planned failure of boom")
    }
}
