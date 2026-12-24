package ru.spliterash.core.statemachine

import ru.spliterash.core.annotations.IllegalTransitionException
import jakarta.persistence.EntityManager
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import ru.spliterash.core.statemachine.OrderState.*
import ru.spliterash.core.test.MutableClock
import ru.spliterash.core.test.ScheduledTasks
import ru.spliterash.core.test.SpCoreTest
import java.time.Duration
import java.time.Instant
import java.util.UUID

@SpCoreTest(
    classes = [MachineApp::class],
    properties = [
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
        "spring.jpa.defer-datasource-initialization=true",
    ],
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
)
@ExtendWith(OutputCaptureExtension::class)
class TimerTest {
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var em: EntityManager
    @Autowired lateinit var orders: OrderMachine
    @Autowired lateinit var arenas: ArenaMachine
    @Autowired lateinit var doors: DoorMachine
    @Autowired lateinit var deliveries: Deliveries
    @Autowired lateinit var clock: MutableClock
    @Autowired lateinit var tasks: ScheduledTasks
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var stateTimers: StateTimers

    @BeforeEach
    fun reset() {
        deliveries.started.clear()
        deliveries.timeoutFailsOnce = false
        deliveries.timeoutGate = null
    }

    @AfterEach
    fun ungate() {
        deliveries.timeoutGate = null
    }

    private fun timers(): List<Map<String, Any?>> = jdbc.queryForList("select task_instance, execution_time from scheduled_tasks where task_name = 'sp-core.state-timeout' order by task_instance")

    private fun newOrder(): UUID = tx.execute { Order().also { em.persist(it) }.id }!!

    private fun newArena(): UUID = tx.execute { Arena().also { em.persist(it) }.id }!!

    private fun order(id: UUID) = tx.execute { em.find(Order::class.java, id)!!.also { em.detach(it) } }!!

    private fun arena(id: UUID) = tx.execute { em.find(Arena::class.java, id)!!.also { em.detach(it) } }!!

    @Test
    fun `entering a timed state queues a task at the deadline, in the creating transaction`() {
        val id = newOrder()
        val rows = timers()
        assertThat(rows).hasSize(1)
        assertThat(rows[0]["task_instance"]).isEqualTo("OrderMachine:$id")
        assertThat((rows[0]["execution_time"] as java.sql.Timestamp).toInstant()).isEqualTo(Instant.parse("2026-01-01T00:30:00Z"))
        assertThat(order(id).stateDeadline).isEqualTo(Instant.parse("2026-01-01T00:30:00Z"))
    }

    @Test
    fun `a rolled back creation leaves no task`() {
        runCatching { tx.executeWithoutResult { em.persist(Order()); error("rollback") } }
        assertThat(timers()).isEmpty()
    }

    @Test
    fun `the deadline fires the timeout transition and drops the task`() {
        val id = newOrder()
        clock.advance(Duration.ofMinutes(31))
        tasks.runDue()
        assertThat(order(id).state).isEqualTo(TIMEOUT_CANCEL)
        assertThat(timers()).isEmpty()
    }

    @Test
    fun `before the deadline nothing fires`() {
        val id = newOrder()
        clock.advance(Duration.ofMinutes(29))
        tasks.runDue()
        assertThat(order(id).state).isEqualTo(WAIT_PAY)
        assertThat(timers()).hasSize(1)
    }

    @Test
    fun `leaving the state cancels the task`() {
        val id = newOrder()
        tx.executeWithoutResult { orders.fire(id, Pay()) }
        assertThat(timers()).isEmpty()
        clock.advance(Duration.ofHours(2))
        tasks.runDue()
        assertThat(order(id).state).isEqualTo(WAIT_DELIVERY)
    }

    @Test
    fun `a rolled back transition keeps the task`() {
        val id = newOrder()
        deliveries.failNext = true
        runCatching { tx.executeWithoutResult { orders.fire(id, Pay()) } }
        assertThat(timers()).hasSize(1)
        assertThat(order(id).state).isEqualTo(WAIT_PAY)
    }

    @Test
    fun `a task that outlived its state is dropped without a transition`() {
        val id = newOrder()
        // The transition committed but its cancel was lost: the task is put back by hand.
        tx.executeWithoutResult { orders.fire(id, Pay()) }
        tx.executeWithoutResult { stateTimers.enter("OrderMachine", id, "WAIT_PAY", Instant.parse("2026-01-01T00:00:00Z"), clock.instant().plusSeconds(1)) }
        clock.advance(Duration.ofMinutes(1))
        tasks.runDue()
        assertThat(order(id).state).isEqualTo(WAIT_DELIVERY)
        assertThat(timers()).isEmpty()
    }

    @Test
    fun `a transition error in the timeout is retried with a backoff and the state stays`() {
        val id = newOrder()
        deliveries.timeoutFailsOnce = true
        clock.advance(Duration.ofMinutes(31))
        runCatching { tasks.runDue(maxIterations = 1) }
        assertThat(order(id).state).isEqualTo(WAIT_PAY)
        val row = timers().single()
        assertThat((row["execution_time"] as java.sql.Timestamp).toInstant()).isAfter(clock.instant())
        clock.advance(Duration.ofMinutes(5))
        tasks.runDue()
        assertThat(order(id).state).isEqualTo(TIMEOUT_CANCEL)
    }

    @Test
    fun `restartOn moves the deadline and the task follows it`() {
        val id = newArena()
        clock.advance(Duration.ofSeconds(40))
        tx.executeWithoutResult { arenas.fire(id, Heartbeat) }
        assertThat(arena(id).stateDeadline).isEqualTo(Instant.parse("2026-01-01T00:01:40Z"))
        clock.advance(Duration.ofSeconds(30)) // 70 s: the first deadline has passed
        tasks.runDue()
        assertThat(arena(id).state).isEqualTo(ArenaState.LIVE)
        assertThat((timers().single()["execution_time"] as java.sql.Timestamp).toInstant()).isEqualTo(Instant.parse("2026-01-01T00:01:40Z"))
        clock.advance(Duration.ofSeconds(31))
        tasks.runDue()
        assertThat(arena(id).state).isEqualTo(ArenaState.AUTO_CLOSED)
    }

    @Test
    fun `a deadline missed by more than maxLateness gets the grace period instead of firing`() {
        val id = newArena()
        clock.advance(Duration.ofMinutes(10)) // the node was down: 9 minutes late, maxLateness is 30 s
        tasks.runDue()
        assertThat(arena(id).state).isEqualTo(ArenaState.LIVE)
        assertThat(arena(id).stateDeadline).isEqualTo(Instant.parse("2026-01-01T00:11:00Z"))
        clock.advance(Duration.ofSeconds(61))
        tasks.runDue()
        assertThat(arena(id).state).isEqualTo(ArenaState.AUTO_CLOSED)
    }

    @Test
    fun `a deadline missed by less than maxLateness fires at once`() {
        val id = newArena()
        clock.advance(Duration.ofSeconds(80)) // 20 s late
        tasks.runDue()
        assertThat(arena(id).state).isEqualTo(ArenaState.AUTO_CLOSED)
    }

    @Test
    fun `a terminal state has no task and a journal row per transition`() {
        val id = newArena()
        tx.executeWithoutResult { arenas.fire(id, Finish) }
        assertThat(timers()).isEmpty()
        assertThat(jdbc.queryForList("select machine, event, from_state, to_state from state_transition_log where entity_id = ?", id)).singleElement().satisfies({ row ->
            assertThat(row.values).containsExactly("ArenaMachine", "Finish", "LIVE", "SETTLED")
        })
    }

    @Test
    fun `a heartbeat every 15 seconds keeps pushing the deadline and the arena stays live`() {
        val id = newArena()
        repeat(8) { n ->
            clock.advance(Duration.ofSeconds(15))
            tx.executeWithoutResult { arenas.fire(id, Heartbeat) }
            assertThat(arena(id).stateDeadline).describedAs("heartbeat #$n").isEqualTo(clock.instant().plusSeconds(60))
            tasks.runDue()
            assertThat(arena(id).state).isEqualTo(ArenaState.LIVE)
        }
        assertThat(jdbc.queryForList("select event from state_transition_log where entity_id = ?", String::class.java, id)).describedAs("ignored heartbeats are not journaled").isEmpty()
    }

    @Test
    fun `when the heartbeats stop the arena closes by timeout within the deadline`() {
        val id = newArena()
        clock.advance(Duration.ofSeconds(30))
        tx.executeWithoutResult { arenas.fire(id, Heartbeat) } // the last one, at 12:00:30; the deadline is 12:01:30
        clock.advance(Duration.ofSeconds(59))
        tasks.runDue()
        assertThat(arena(id).state).isEqualTo(ArenaState.LIVE)
        clock.advance(Duration.ofSeconds(2))
        tasks.runDue()
        assertThat(arena(id).state).isEqualTo(ArenaState.AUTO_CLOSED)
        assertThat(timers()).isEmpty()
    }

    @Test
    fun `a heartbeat that commits while the timer runs wins - the timer sees the new deadline and moves to it`() {
        val id = newArena()
        clock.advance(Duration.ofSeconds(61)) // the timer is due, 1 s late (inside maxLateness)
        val parked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val heartbeat = CompletableFuture.runAsync {
            tx.executeWithoutResult {
                arenas.fire(id, Heartbeat) // locks the row FOR UPDATE and moves the deadline
                parked.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        assertThat(parked.await(10, TimeUnit.SECONDS)).isTrue()
        val timer = CompletableFuture.runAsync { tasks.runDue() }
        Thread.sleep(400)
        assertThat(timer.isDone).describedAs("the timer waits for the row lock of the heartbeat").isFalse()
        release.countDown()
        heartbeat.get(10, TimeUnit.SECONDS)
        timer.get(10, TimeUnit.SECONDS)
        assertThat(arena(id).state).isEqualTo(ArenaState.LIVE)
        assertThat(arena(id).stateDeadline).isEqualTo(Instant.parse("2026-01-01T00:02:01Z"))
        assertThat((timers().single()["execution_time"] as java.sql.Timestamp).toInstant()).isEqualTo(Instant.parse("2026-01-01T00:02:01Z"))
    }

    @Test
    fun `a version conflict in the timer is retried and the retry sees the new state and fires nothing`() {
        val id = newOrder()
        clock.advance(Duration.ofMinutes(31))
        val parked = CountDownLatch(1)
        val release = CountDownLatch(1)
        deliveries.timeoutGate = { parked.countDown(); release.await(10, TimeUnit.SECONDS) }
        val timer = CompletableFuture.runAsync { runCatching { tasks.runDue(maxIterations = 1) } }
        assertThat(parked.await(10, TimeUnit.SECONDS)).isTrue()
        deliveries.timeoutGate = null
        tx.executeWithoutResult { orders.fire(id, Pay()) } // commits while the timer holds a stale WAIT_PAY
        release.countDown()
        timer.get(10, TimeUnit.SECONDS)
        assertThat(order(id).state).describedAs("the timer's own change was rolled back by the conflict").isEqualTo(WAIT_DELIVERY)
        val row = timers().single()
        assertThat((row["execution_time"] as java.sql.Timestamp).toInstant()).describedAs("backoff").isAfter(clock.instant())
        clock.advance(Duration.ofMinutes(5))
        tasks.runDue()
        assertThat(order(id).state).isEqualTo(WAIT_DELIVERY)
        assertThat(timers()).isEmpty()
        assertThat(jdbc.queryForList("select 1 from shop_order where id = ? and state = 'TIMEOUT_CANCEL'", id)).isEmpty()
    }

    @Test
    fun `a timeout whose guard became false is a WARN and the task is dropped without retries`(output: CapturedOutput) {
        val id = newOrder()
        jdbc.update("update shop_order set payed = true where id = ?", id) // the guard notPayed is false now, and no other transition handles StateTimeout
        clock.advance(Duration.ofMinutes(31))
        tasks.runDue()
        assertThat(order(id).state).isEqualTo(WAIT_PAY)
        assertThat(timers()).isEmpty()
        assertThat(output.all).contains("found no transition")
    }

    @Test
    fun `an illegal transition of another machine inside the timeout action rolls back and is retried`() {
        val id = newOrder()
        deliveries.timeoutGate = { throw IllegalTransitionException("Finish", "SETTLED", emptyList()) }
        clock.advance(Duration.ofMinutes(31))
        runCatching { tasks.runDue(maxIterations = 1) }
        assertThat(order(id).state).isEqualTo(WAIT_PAY)
        assertThat(timers()).hasSize(1)
        deliveries.timeoutGate = null
        clock.advance(Duration.ofMinutes(5))
        tasks.runDue()
        assertThat(order(id).state).isEqualTo(TIMEOUT_CANCEL)
    }

    @Test
    fun `a timer set while the task of an earlier state is ending is not lost`() {
        val id = tx.execute { Door().also { em.persist(it) }.id }!!
        tx.executeWithoutResult { stateTimers.enter("DoorMachine", id, "OPEN", Instant.parse("2026-01-01T00:00:00Z"), clock.instant()) }
        val timer = tx.execute {
            em.find(Door::class.java, id, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
            // The task finds the door closed and has nothing to do, but it cannot end before this transaction does.
            val running = CompletableFuture.runAsync { tasks.runDue(maxIterations = 1) }
            while (jdbc.queryForObject("select picked from scheduled_tasks", Boolean::class.java) != true) Thread.sleep(20)
            Thread.sleep(300)
            doors.fire(id, Open)
            running
        }!!
        timer.get(10, TimeUnit.SECONDS)
        assertThat((timers().single()["execution_time"] as java.sql.Timestamp).toInstant()).isEqualTo(clock.instant().plusSeconds(60))
        clock.advance(Duration.ofSeconds(61))
        tasks.runDue()
        assertThat(tx.execute { em.find(Door::class.java, id).state }).isEqualTo(DoorState.CLOSED)
    }
}
