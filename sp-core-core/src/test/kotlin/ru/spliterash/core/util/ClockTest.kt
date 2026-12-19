package ru.spliterash.core.util

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.config.SpCoreClockAutoConfiguration
import ru.spliterash.core.data.outbox.Outbox
import ru.spliterash.core.data.outbox.OutboxApp
import ru.spliterash.core.data.outbox.OutboxTest
import ru.spliterash.core.data.outbox.Parcel
import ru.spliterash.core.data.outbox.Ping
import ru.spliterash.core.data.outbox.RecordingTask
import ru.spliterash.core.test.MutableClock
import ru.spliterash.core.test.ScheduledTasks
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset

@SpringBootTest(classes = [OutboxApp::class], properties = ["sp-core.test.outbox-manual=true"])
class ClockTest : OutboxTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var clock: MutableClock
    @Autowired lateinit var outbox: Outbox
    @Autowired lateinit var task: RecordingTask
    @Autowired lateinit var drain: ScheduledTasks
    @Autowired lateinit var jdbc: JdbcTemplate

    private fun parcel() = Parcel().also { it.label = "p" }.also { p -> tx.executeWithoutResult { em.persist(p) } }

    @Test
    fun `moving the clock by a day moves the timestamps of new records`() {
        val before = parcel()
        clock.advance(Duration.ofDays(1))
        val after = parcel()

        assertThat(Duration.between(before.createdAt, after.createdAt)).isEqualTo(Duration.ofDays(1))
        assertThat(after.createdAt).isEqualTo(clock.instant())
    }

    @Test
    fun `moving the clock makes an outbox task due`() {
        jdbc.execute("delete from scheduled_tasks")
        task.reset()
        val queuedAt = clock.instant()
        tx.executeWithoutResult { outbox.afterCommit(task, "clock", Duration.ofHours(6)) { Ping(note = "later") } }

        val due = jdbc.queryForObject("select execution_time from scheduled_tasks", java.sql.Timestamp::class.java)!!.toInstant()
        assertThat(due).isEqualTo(queuedAt.plus(Duration.ofHours(6)))
        drain.runDue()
        assertThat(task.seen).isEmpty()

        clock.advance(Duration.ofHours(6))
        drain.runDue()
        assertThat(task.seen).containsExactly("later:-")
    }

    @Test
    fun `without an application clock the default is the system clock in UTC`() {
        ApplicationContextRunner().withConfiguration(AutoConfigurations.of(SpCoreClockAutoConfiguration::class.java)).run { context ->
            assertThat(context.getBean(Clock::class.java).zone).isEqualTo(ZoneOffset.UTC)
        }
    }
}
