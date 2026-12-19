package ru.spliterash.core.data.outbox

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.concurrency.inParallel
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@SpringBootTest(classes = [OutboxApp::class])
class OutboxIdempotencyTest : OutboxTest() {
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var outbox: Outbox
    @Autowired lateinit var task: RecordingTask
    @Autowired lateinit var jdbc: JdbcTemplate

    @BeforeEach
    fun clean() {
        jdbc.execute("delete from scheduled_tasks")
        task.reset()
    }

    /** The second transaction starts its insert while the first one is still open: it waits and then hits the unique key. */
    private fun queueTwiceAtOnce(key: String, delay: Duration): List<Boolean> {
        val firstQueued = CountDownLatch(1)
        return inParallel(
            {
                tx.execute {
                    val created = outbox.afterCommit(task, key, delay) { Ping(note = "first") }
                    firstQueued.countDown()
                    Thread.sleep(600)
                    created
                }!!
            },
            {
                firstQueued.await(5, TimeUnit.SECONDS)
                tx.execute { outbox.afterCommit(task, key, delay) { Ping(note = "second") } }!!
            },
        ).map { it.get() }
    }

    @Test
    fun `two parallel transactions with one key both commit and leave one task`() {
        val created = queueTwiceAtOnce("match-1:7", Duration.ofHours(1))

        assertThat(created).containsExactlyInAnyOrder(true, false)
        assertThat(jdbc.queryForObject("select count(*) from scheduled_tasks where task_instance = 'match-1:7'", Int::class.java)).isEqualTo(1)
    }

    @Test
    fun `the one task runs once`() {
        queueTwiceAtOnce("match-1:8", Duration.ZERO)

        assertThat(task.done.await(10, TimeUnit.SECONDS)).isTrue()
        Thread.sleep(500)
        assertThat(task.seen).hasSize(1)
    }

    @Test
    fun `queueing the same key again while the task waits creates nothing`() {
        assertThat(tx.execute { outbox.afterCommit(task, "again", Duration.ofHours(1)) { Ping() } }).isTrue()
        assertThat(tx.execute { outbox.afterCommit(task, "again", Duration.ofHours(1)) { Ping() } }).isFalse()
    }
}
