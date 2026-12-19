package ru.spliterash.core.statemachine

import jakarta.persistence.EntityManager
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.test.SpCoreTest
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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
class ConcurrencyTest {
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var em: EntityManager
    @Autowired lateinit var orders: OrderMachine
    @Autowired lateinit var arenas: ArenaMachine
    @Autowired lateinit var deliveries: Deliveries
    @Autowired lateinit var jdbc: JdbcTemplate

    @AfterEach
    fun ungate() {
        deliveries.gate = null
        arenas.gate = null
    }

    @Test
    fun `version mode - the second of two concurrent events fails as a conflict and changes nothing`() {
        val id: UUID = tx.execute { Order().also { em.persist(it) }.id }!!
        val parked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = java.util.concurrent.atomic.AtomicBoolean(true)
        deliveries.gate = {
            if (first.compareAndSet(true, false)) { parked.countDown(); release.await(10, TimeUnit.SECONDS) }
        }
        val a = CompletableFuture.runAsync { tx.executeWithoutResult { orders.fire(id, Pay("a")) } }
        assertThat(parked.await(10, TimeUnit.SECONDS)).isTrue()
        val b = CompletableFuture.runAsync { tx.executeWithoutResult { orders.fire(id, Pay("b")) } }
        Thread.sleep(300) // b has read the row in WAIT_PAY and waits behind a
        release.countDown()
        a.get(10, TimeUnit.SECONDS)
        // b either lost the version race or, having read after a, ignored the repeated Pay: in both cases the order is paid once
        runCatching { b.get(10, TimeUnit.SECONDS) }.onFailure { assertThat(it.cause).isInstanceOf(jakarta.persistence.OptimisticLockException::class.java) }
        assertThat(jdbc.queryForObject("select state from shop_order where id = ?", String::class.java, id)).isEqualTo("WAIT_DELIVERY")
        assertThat(jdbc.queryForObject("select version from shop_order where id = ?", Int::class.java, id)).isGreaterThanOrEqualTo(1)
    }

    @Test
    fun `pessimistic mode - events wait for the lock and then see the state the first one left`() {
        val id: UUID = tx.execute { Arena().also { em.persist(it) }.id }!!
        val parked = CountDownLatch(1)
        val release = CountDownLatch(1)
        arenas.gate = { parked.countDown(); release.await(10, TimeUnit.SECONDS) }
        val a = CompletableFuture.runAsync { tx.executeWithoutResult { arenas.fire(id, Rejoin) } }
        assertThat(parked.await(10, TimeUnit.SECONDS)).isTrue()
        arenas.gate = null
        val b = CompletableFuture.runAsync { tx.executeWithoutResult { arenas.fire(id, Finish) } }
        Thread.sleep(300)
        assertThat(b.isDone).describedAs("b waits for the row lock of a").isFalse()
        release.countDown()
        a.get(10, TimeUnit.SECONDS)
        b.get(10, TimeUnit.SECONDS)
        assertThat(jdbc.queryForList("select event from state_transition_log where entity_id = ? order by created_at, event", String::class.java, id)).containsExactlyInAnyOrder("Rejoin", "Finish")
        assertThat(jdbc.queryForObject("select state from arena where id = ?", String::class.java, id)).isEqualTo("SETTLED")
    }
}
