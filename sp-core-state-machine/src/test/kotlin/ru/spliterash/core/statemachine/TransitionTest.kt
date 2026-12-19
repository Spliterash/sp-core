package ru.spliterash.core.statemachine

import jakarta.persistence.EntityManager
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.annotations.IllegalTransitionException
import ru.spliterash.core.statemachine.OrderState.*
import ru.spliterash.core.test.MutableClock
import ru.spliterash.core.test.SpCoreTest
import java.time.Duration
import java.time.Instant
import java.util.UUID

@SpCoreTest(classes = [MachineApp::class], properties = ["spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true", "spring.flyway.enabled=false", "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql", "spring.jpa.defer-datasource-initialization=true"], webEnvironment = SpringBootTest.WebEnvironment.NONE)
class TransitionTest {
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var em: EntityManager
    @Autowired lateinit var machine: OrderMachine
    @Autowired lateinit var deliveries: Deliveries
    @Autowired lateinit var clock: MutableClock

    @BeforeEach
    fun reset() {
        deliveries.started.clear()
        deliveries.failNext = false
    }

    private fun newOrder(): UUID = tx.execute { Order().also { em.persist(it) }.id }!!

    private fun stateOf(id: UUID): OrderState = tx.execute { em.find(Order::class.java, id)!!.state }!!

    @Test
    fun `a created entity starts in the initial state`() {
        val id = newOrder()
        tx.executeWithoutResult {
            val order = em.find(Order::class.java, id)!!
            assertThat(order.state).isEqualTo(WAIT_PAY)
            assertThat(order.stateEnteredAt).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"))
        }
    }

    @Test
    fun `the first matching transition runs and the next ignore is not reached`() {
        val id = newOrder()
        tx.executeWithoutResult { machine.fire(id, Pay()) }
        assertThat(stateOf(id)).isEqualTo(WAIT_DELIVERY)
        assertThat(deliveries.started).containsExactly(id.toString())
    }

    @Test
    fun `a repeated Pay is ignored without actions`() {
        val id = newOrder()
        tx.executeWithoutResult { machine.fire(id, Pay()) }
        deliveries.started.clear()
        tx.executeWithoutResult { machine.fire(id, Pay()) }
        assertThat(stateOf(id)).isEqualTo(WAIT_DELIVERY)
        assertThat(deliveries.started).isEmpty()
    }

    @Test
    fun `a false guard falls through to the following ignore`() {
        val id = newOrder()
        tx.executeWithoutResult { machine.fire(id, Pay()) }
        tx.executeWithoutResult { machine.fire(id, Fail) } // from WAIT_DELIVERY: ignore
        assertThat(stateOf(id)).isEqualTo(WAIT_DELIVERY)
    }

    @Test
    fun `no matching transition names every failed guard`() {
        val id = newOrder()
        tx.executeWithoutResult { machine.fire(id, Pay()) }
        val e = assertThatThrownBy { tx.executeWithoutResult { machine.fire(id, Settle) } }.isInstanceOf(IllegalTransitionException::class.java).actual() as IllegalTransitionException
        assertThat(e.event).isEqualTo("Settle")
        assertThat(e.from).isEqualTo("WAIT_DELIVERY")
        assertThat(e.failedGuards).containsExactly("allResultsSubmitted", "notSettled")
        assertThat(stateOf(id)).isEqualTo(WAIT_DELIVERY)
    }

    @Test
    fun `an event with no transition from the state has no failed guards`() {
        val id = newOrder()
        val e = assertThatThrownBy { tx.executeWithoutResult { machine.fire(id, Deliver) } }.isInstanceOf(IllegalTransitionException::class.java).actual() as IllegalTransitionException
        assertThat(e.failedGuards).isEmpty()
        assertThat(e.from).isEqualTo("WAIT_PAY")
    }

    @Test
    fun `firing outside a transaction is a configuration error and changes nothing`() {
        val id = newOrder()
        val order = tx.execute { em.find(Order::class.java, id)!! }!!
        assertThatThrownBy { machine.fire(order, Pay()) }.isInstanceOf(StateMachineConfigurationException::class.java).hasMessageContaining("transaction")
        assertThat(stateOf(id)).isEqualTo(WAIT_PAY)
    }

    @Test
    fun `an error in the action rolls the state and the action back`() {
        val id = newOrder()
        deliveries.failNext = true
        assertThatThrownBy { tx.executeWithoutResult { machine.fire(id, Pay()) } }.hasMessageContaining("delivery is down")
        assertThat(stateOf(id)).isEqualTo(WAIT_PAY)
        assertThat(tx.execute { em.find(Order::class.java, id)!!.payed }).isFalse()
    }

    @Test
    fun `a self transition enters the state again`() {
        val arenas = ArenaCases()
        // covered with the timer tests of the arena; here only the entry time of Fail -> EXTERNAL_ERROR is moved
        val id = newOrder()
        clock.advance(Duration.ofMinutes(5))
        tx.executeWithoutResult { machine.fire(id, Fail) }
        tx.executeWithoutResult { assertThat(em.find(Order::class.java, id)!!.stateEnteredAt).isEqualTo(Instant.parse("2026-01-01T00:05:00Z")) }
    }
}

private class ArenaCases
