package ru.spliterash.core.statemachine

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Bean
import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.StateLock
import ru.spliterash.core.annotations.StateMachineOptions
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.statemachine.OrderState.*
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

enum class OrderState { WAIT_PAY, WAIT_DELIVERY, DELIVERED, TIMEOUT_CANCEL, EXTERNAL_ERROR }

@Entity
@Table(name = "shop_order")
class Order : BaseEntity(), StateHolder<OrderState> {
    @Enumerated(EnumType.STRING)
    override lateinit var state: OrderState
    override lateinit var stateEnteredAt: Instant
    override var stateDeadline: Instant? = null
    var payed: Boolean = false
}

sealed interface OrderEvent : StateEvent
data class Pay(val paymentId: String = "p") : OrderEvent
data object Fail : OrderEvent
data object Deliver : OrderEvent
data object Settle : OrderEvent

/** What the actions of the machines did, in the order they ran. */
@Component
class Deliveries {
    val started = CopyOnWriteArrayList<String>()
    @Volatile var failNext = false
    @Volatile var timeoutFailsOnce = false

    /** Called inside the action of the timeout transition; a test parks the timer here while another transaction commits. */
    @Volatile var timeoutGate: (() -> Unit)? = null

    /** Called inside the action; a test parks the first caller here to line another transaction up behind it. */
    @Volatile var gate: ((Order) -> Unit)? = null

    fun start(order: Order) {
        gate?.invoke(order)
        if (failNext) { failNext = false; error("delivery is down") }
        started += order.id.toString()
    }
}

@Component
class OrderMachine(private val deliveries: Deliveries) : StateMachine<Order, OrderState, OrderEvent>() {
    override fun define() = machine {
        // region:order-machine
        initial(WAIT_PAY)
        terminal(DELIVERED)
        on<Pay> {
            from(WAIT_PAY, EXTERNAL_ERROR, TIMEOUT_CANCEL).goto(WAIT_DELIVERY).given("notPayed") { !it.entity.payed }.then { it.entity.payed = true; deliveries.start(it.entity) }
            from(WAIT_DELIVERY, DELIVERED).ignore()
        }
        on<Fail> {
            from(WAIT_PAY).goto(EXTERNAL_ERROR).given("notPayed") { !it.entity.payed }
            from(WAIT_DELIVERY, EXTERNAL_ERROR).ignore()
        }
        on<Deliver> { from(WAIT_DELIVERY).goto(DELIVERED) }
        on<Settle> {
            from(WAIT_DELIVERY).goto(DELIVERED).given("allResultsSubmitted") { false }
            from(WAIT_DELIVERY).goto(DELIVERED).given("notSettled") { false }
        }
        on<StateTimeout> {
            from(WAIT_PAY).goto(TIMEOUT_CANCEL).given("notPayed") { !it.entity.payed }.then { deliveries.timeoutGate?.invoke(); if (deliveries.timeoutFailsOnce) { deliveries.timeoutFailsOnce = false; error("provider is down") } }
        }
        timeout(WAIT_PAY, after = 30.minutes)
        // endregion:order-machine
    }
}

enum class ArenaState { LIVE, AUTO_CLOSED, SETTLED }

@Entity
class Arena : BaseEntity(), StateHolder<ArenaState> {
    @Enumerated(EnumType.STRING)
    override lateinit var state: ArenaState
    override lateinit var stateEnteredAt: Instant
    override var stateDeadline: Instant? = null
}

sealed interface ArenaEvent : StateEvent
data object Heartbeat : ArenaEvent
data object Finish : ArenaEvent
data object Rejoin : ArenaEvent

@Component
@StateMachineOptions(lock = StateLock.PESSIMISTIC_WRITE, log = true)
class ArenaMachine : StateMachine<Arena, ArenaState, ArenaEvent>() {
    /** Parks the transition of Rejoin inside its transaction, with the row already locked. */
    @Volatile var gate: (() -> Unit)? = null

    override fun define() = machine {
        initial(ArenaState.LIVE)
        terminal(ArenaState.AUTO_CLOSED, ArenaState.SETTLED)
        on<Heartbeat> { from(ArenaState.LIVE).ignore() }
        on<Rejoin> { from(ArenaState.LIVE).goto(ArenaState.LIVE).then { gate?.invoke() } }
        on<Finish> { from(ArenaState.LIVE).goto(ArenaState.SETTLED) }
        on<StateTimeout> { from(ArenaState.LIVE).goto(ArenaState.AUTO_CLOSED) }
        timeout(ArenaState.LIVE, after = 60.seconds, restartOn = listOf(Heartbeat::class), graceAfterDowntime = 60.seconds, maxLateness = 30.seconds)
    }
}

enum class DoorState { CLOSED, OPEN }

@Entity
class Door : BaseEntity(), StateHolder<DoorState> {
    @Enumerated(EnumType.STRING)
    override lateinit var state: DoorState
    override lateinit var stateEnteredAt: Instant
    override var stateDeadline: Instant? = null
}

sealed interface DoorEvent : StateEvent
data object Open : DoorEvent
data object Close : DoorEvent

/** Goes back and forth between a state without a timer and one with it. */
@Component
class DoorMachine : StateMachine<Door, DoorState, DoorEvent>() {
    override fun define() = machine {
        initial(DoorState.CLOSED)
        on<Open> { from(DoorState.CLOSED).goto(DoorState.OPEN) }
        on<Close> { from(DoorState.OPEN).goto(DoorState.CLOSED) }
        on<StateTimeout> { from(DoorState.OPEN).goto(DoorState.CLOSED) }
        timeout(DoorState.OPEN, after = 60.seconds)
    }
}

@SpringBootApplication(scanBasePackageClasses = [Order::class])
@EntityScan(basePackageClasses = [Order::class])
class MachineApp {
    @Bean
    fun meters(): MeterRegistry = SimpleMeterRegistry()
}

val machineProperties = arrayOf(
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.flyway.enabled=false",
    "spring.sql.init.mode=always",
    "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
    "spring.jpa.defer-datasource-initialization=true",
)
