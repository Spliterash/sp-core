package ru.spliterash.core.test

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.outbox.Outbox
import java.time.Duration

@SpCoreTest(classes = [KitApp::class], properties = [KIT_PROPERTIES_DDL, "spring.flyway.enabled=false", "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql", "spring.jpa.defer-datasource-initialization=true"], webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ScheduledTasksTest {
    @Autowired lateinit var tasks: ScheduledTasks
    @Autowired lateinit var outbox: Outbox
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var chain: ChainTask
    @Autowired lateinit var clock: MutableClock

    @Test
    fun `a task of the future waits for the clock`() {
        chain.seen.clear()
        tx.executeWithoutResult { outbox.afterCommit(chain, "later", Duration.ofMinutes(1)) { Link(0) } }

        tasks.runDue()
        assertThat(chain.seen).isEmpty()

        clock.advance(Duration.ofMinutes(1))
        tasks.runDue()
        assertThat(chain.seen).containsExactly(0)
    }

    @Test
    fun `a task that queues a task is run to the end by one call`() {
        chain.seen.clear()
        // region:run-due
        tx.executeWithoutResult { outbox.afterCommit(chain, "start") { Link(3) } }

        tasks.runDue() // runs the task and the tasks it queued, until nothing is due

        assertThat(chain.seen).containsExactly(3, 2, 1, 0)
        // endregion:run-due
    }

    @Test
    fun `an endless chain fails the test with the name of the task`() {
        chain.seen.clear()
        tx.executeWithoutResult { outbox.afterCommit(chain, "forever") { Link(0, endless = true) } }

        assertThatThrownBy { tasks.runDue(maxIterations = 5) }.isInstanceOf(AssertionError::class.java).hasMessageContaining("chain").hasMessageContaining("5 rounds")
    }
}
