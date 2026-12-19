package ru.spliterash.core.data.outbox

import io.micrometer.core.instrument.MeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.test.MutableClock
import ru.spliterash.core.test.ScheduledTasks
import java.time.Duration
import java.time.Instant

@SpringBootTest(classes = [OutboxApp::class], properties = ["sp-core.test.outbox-manual=true"])
class OutboxRetryTest : OutboxTest() {
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var outbox: Outbox
    @Autowired lateinit var task: RecordingTask
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var clock: MutableClock
    @Autowired lateinit var drain: ScheduledTasks
    @Autowired lateinit var meters: MeterRegistry

    @BeforeEach
    fun clean() {
        jdbc.execute("delete from scheduled_tasks")
        task.reset()
    }

    private fun executionTime(): Instant = jdbc.queryForObject("select execution_time from scheduled_tasks", java.sql.Timestamp::class.java)!!.toInstant()

    private fun runFailing() = runCatching { drain.runDue() }.exceptionOrNull()

    @Test
    fun `pauses grow, and after a success the task is gone`() {
        task.failuresLeft.set(2)
        tx.executeWithoutResult { outbox.afterCommit(task, "retry") { Ping(note = "flaky") } }

        assertThat(runFailing()).hasMessageContaining("planned failure")
        val firstPause = Duration.between(clock.instant(), executionTime())
        clock.advance(firstPause)
        assertThat(runFailing()).hasMessageContaining("planned failure")
        val secondPause = Duration.between(clock.instant(), executionTime())
        clock.advance(secondPause)
        drain.runDue()

        assertThat(firstPause).isEqualTo(Duration.ofSeconds(10))
        assertThat(secondPause).isEqualTo(Duration.ofSeconds(20))
        assertThat(task.seen).containsExactly("flaky:-")
        assertThat(jdbc.queryForObject("select count(*) from scheduled_tasks", Int::class.java)).isZero()
    }

    @Test
    fun `twenty failures keep the task in the queue with a pause of at most an hour and a counted metric`() {
        task.failuresLeft.set(1000)
        tx.executeWithoutResult { outbox.afterCommit(task, "forever") { Ping(note = "broken") } }
        val before = meters.counter("sp_core_outbox_failures", "task", "record").count()

        repeat(20) {
            assertThat(runFailing()).isNotNull()
            clock.advance(Duration.between(clock.instant(), executionTime()))
        }

        assertThat(jdbc.queryForObject("select count(*) from scheduled_tasks", Int::class.java)).isEqualTo(1)
        assertThat(jdbc.queryForObject("select consecutive_failures from scheduled_tasks", Int::class.java)).isEqualTo(20)
        assertThat(runFailing()).isNotNull()
        assertThat(Duration.between(clock.instant(), executionTime())).isLessThanOrEqualTo(Duration.ofHours(1))
        assertThat(meters.counter("sp_core_outbox_failures", "task", "record").count() - before).isEqualTo(21.0)
    }

    @Test
    fun `the default policy doubles up to the ceiling`() {
        val delays = (0..12).map { RetryPolicy.DEFAULT.delayAfter(it) }
        assertThat(delays.take(3)).containsExactly(Duration.ofSeconds(10), Duration.ofSeconds(20), Duration.ofSeconds(40))
        assertThat(delays.last()).isEqualTo(Duration.ofHours(1))
        assertThat(RetryPolicy.DEFAULT.delayAfter(10_000)).isEqualTo(Duration.ofHours(1))
    }
}
