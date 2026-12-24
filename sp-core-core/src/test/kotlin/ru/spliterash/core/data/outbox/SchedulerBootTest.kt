package ru.spliterash.core.data.outbox

import com.github.kagkarlsson.scheduler.Scheduler
import com.github.kagkarlsson.scheduler.boot.config.DbSchedulerStarter
import com.github.kagkarlsson.scheduler.boot.config.startup.ContextReadyStart
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate

@SpringBootTest(classes = [OutboxApp::class])
class SchedulerBootTest : OutboxTest() {
    @Autowired lateinit var scheduler: Scheduler
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var starter: DbSchedulerStarter

    @Test
    fun `the scheduler starts on PostgreSQL 17 with the sp-core schema and knows the outbox task`() {
        assertThat(scheduler.schedulerState.isStarted).isTrue()
        assertThat(jdbc.queryForObject("select count(*) from scheduled_tasks", Int::class.java)).isZero()
        assertThat(jdbc.queryForObject("select count(*) from pg_indexes where tablename = 'scheduled_tasks'", Int::class.java)).isEqualTo(4)
    }

    @Test
    fun `tasks start only after the whole context is ready`() {
        assertThat(starter).isInstanceOf(ContextReadyStart::class.java)
    }
}
