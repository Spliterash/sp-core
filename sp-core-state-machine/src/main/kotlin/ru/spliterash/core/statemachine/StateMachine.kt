package ru.spliterash.core.statemachine

import jakarta.persistence.LockModeType
import org.slf4j.LoggerFactory
import org.springframework.core.ResolvableType
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.spliterash.core.annotations.IllegalTransitionException
import ru.spliterash.core.annotations.StateLock
import ru.spliterash.core.annotations.StateMachineOptions
import ru.spliterash.core.data.entity.BaseEntity
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * The lifecycle of an entity as a table of transitions. Declare it as a Spring component; `define()` must be a pure description
 * (dependencies are used only inside guards and actions), because the build runs it without a Spring context.
 *
 * ```
 * @Component
 * class OrderMachine(private val delivery: StartDelivery) : StateMachine<Order, OrderState, OrderEvent>() {
 *     override fun define() = machine {
 *         initial(WAIT_PAY); terminal(DELIVERED)
 *         on<Pay> { from(WAIT_PAY).goto(WAIT_DELIVERY).given("notPayed") { !it.entity.payed }.then { delivery(it.entity) } }
 *         timeout(WAIT_PAY, after = 30.minutes)
 *     }
 * }
 * ```
 *
 * Options (`lock`, `log`) come from [StateMachineOptions] on the class.
 */
abstract class StateMachine<E, S : Enum<S>, V : StateEvent> where E : BaseEntity, E : StateHolder<S> {
    /** The table of transitions. */
    abstract fun define(): MachineDefinition<E, S>

    /** The builder of [define]. */
    protected fun machine(block: MachineBuilder<E, S>.() -> Unit): MachineDefinition<E, S> = MachineBuilder<E, S>().apply(block).build()

    private var runtimeOrNull: StateMachineRuntime? = null
    private val runtime: StateMachineRuntime get() = runtimeOrNull ?: throw StateMachineConfigurationException("$name is not attached to a Spring context")

    private val userClass: Class<*> get() = org.springframework.util.ClassUtils.getUserClass(javaClass)

    /** The name of the machine: its class name; it names it in the journal, the timers, metrics and diagrams. */
    val name: String get() = userClass.simpleName

    private val options: StateMachineOptions? get() = userClass.getAnnotation(StateMachineOptions::class.java)
    internal val lock: StateLock get() = options?.lock ?: StateLock.VERSION
    internal val logged: Boolean get() = options?.log == true

    /** The entity class the machine is for. */
    @Suppress("UNCHECKED_CAST")
    val entityClass: Class<E> get() = ResolvableType.forClass(userClass).`as`(StateMachine::class.java).getGeneric(0).resolve() as Class<E>

    private var definitionOrNull: MachineDefinition<E, S>? = null

    /** The table, built once. */
    val definition: MachineDefinition<E, S>
        get() = definitionOrNull ?: synchronized(this) { definitionOrNull ?: define().also { definitionOrNull = it } }

    internal fun attach(runtime: StateMachineRuntime) {
        runtimeOrNull = runtime
    }

    /**
     * Applies [event] to [entity]: the first transition of the event whose source is the current state and whose conditions all hold
     * is executed in the current transaction. Throws [IllegalTransitionException] when none fits, naming the conditions that said no.
     * Needs an active transaction ([org.springframework.transaction.annotation.Propagation.MANDATORY]).
     */
    fun fire(entity: E, event: V) = fireAny(entity, event)

    /**
     * The same for an entity loaded by id: a machine with `lock = PESSIMISTIC_WRITE` loads the row `FOR UPDATE` first, so the guards
     * are checked against the state the previous event left.
     */
    fun fire(id: UUID, event: V): E {
        requireTransaction()
        val entity = load(id) ?: throw ru.spliterash.core.annotations.NotFoundException(entityClass.simpleName, id)
        fireAny(entity, event)
        return entity
    }

    internal fun load(id: UUID): E? =
        if (lock == StateLock.PESSIMISTIC_WRITE) runtime.entityManager.find(entityClass, id, LockModeType.PESSIMISTIC_WRITE) else runtime.entityManager.find(entityClass, id)

    private fun requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw StateMachineConfigurationException("$name: an event must be fired inside a transaction (Propagation.MANDATORY)")
        }
    }

    internal fun now(): Instant = runtime.clock.instant().truncatedTo(ChronoUnit.MICROS)

    /** Sets the initial state of an entity that is being created; the timer is queued once the row has an id. */
    internal fun initialize(entity: E) {
        val def = definition
        val explicit = try { entity.stateEnteredAt; true } catch (_: UninitializedPropertyAccessException) { false } catch (_: NullPointerException) { false }
        if (explicit) return
        entity.state = def.initial
        entity.stateEnteredAt = now()
        entity.stateDeadline = def.timers[def.initial]?.let { entity.stateEnteredAt.plus(it.after) }
    }

    /** Queues the timer of a created entity whose state has one. */
    internal fun afterCreate(entity: E) {
        val deadline = entity.stateDeadline ?: return
        runtime.timers?.enter(name, entity.id, entity.state.name, entity.stateEnteredAt, deadline)
    }

    internal fun fireAny(entity: E, event: StateEvent) {
        val from = entity.state
        attempt(entity, event)?.let { throw IllegalTransitionException(event.javaClass.simpleName, from.name, it) }
    }

    /** Executes the transition of [event]; when none fits, nothing is changed and the names of the conditions that said no are returned. */
    private fun attempt(entity: E, event: StateEvent): List<String>? {
        requireTransaction()
        if (lock == StateLock.PESSIMISTIC_WRITE && runtime.entityManager.contains(entity)) {
            // The row must exist before it can be locked; the lock also checks that the version is still the current one.
            runtime.entityManager.flush()
            runtime.entityManager.lock(entity, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
        }
        val def = definition
        val from = entity.state
        val ctx = Ctx(entity, event)
        val failed = LinkedHashSet<String>()
        val candidates = def.transitions.filter { it.event.isInstance(event) && from in it.from }
        for (t in candidates) {
            val refusal = t.guards.firstOrNull { !it.test(ctx) }
            if (refusal != null) {
                failed += refusal.name
                continue
            }
            execute(entity, event, t, from, ctx)
            return null
        }
        runtime.metrics.illegal(name, event.javaClass.simpleName, from.name)
        return failed.toList()
    }

    private fun execute(entity: E, event: StateEvent, t: Transition<E, S>, from: S, ctx: Ctx<E, StateEvent>) {
        val def = definition
        val to = t.to
        if (to == null) {
            // An ignored event still proves the entity is alive: it extends the timer of its state.
            val timer = def.timers[from]
            if (timer != null && timer.restartOn.any { it.isInstance(event) }) extend(entity, timer)
            return
        }
        val at = now()
        if (def.timers[from] != null) runtime.timers?.exit(name, entity.id)
        entity.state = to
        entity.stateEnteredAt = at
        val timer = def.timers[to]
        entity.stateDeadline = timer?.let { at.plus(it.after) }
        if (timer != null) {
            val timers = runtime.timers ?: throw StateMachineConfigurationException("$name has a timer, but there is no db-scheduler")
            timers.enter(name, entity.id, to.name, at, entity.stateDeadline!!) { runtime.entityManager.lock(entity, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE) }
        }
        t.action?.invoke(ctx)
        if (logged) runtime.log?.write(name, entity.id, event.javaClass.simpleName, from.name, to.name, t.guards.map { it.name })
        runtime.metrics.transition(name, event.javaClass.simpleName, from.name, to.name)
        // The flush makes a concurrent change of the row a conflict of this call, not of the commit.
        runtime.entityManager.flush()
    }

    private fun extend(entity: E, timer: StateTimer<S>) {
        entity.stateDeadline = now().plus(timer.after)
        runtime.entityManager.flush()
    }

    /** One run of the timer task, in its own transaction. Returns [data] when its timer is to be dropped although the entity is still in that state. */
    internal fun onTimer(id: UUID, data: StateTimeoutData): StateTimeoutData? {
        val entity = load(id)
        val state = entity?.state
        val deadline = entity?.stateDeadline
        val timer = state?.let { definition.timers[it] }
        if (deadline == null || timer == null || dataOf(entity) != data) {
            // Gone, or in another state than the task was set for: [nextTimer] takes over whatever timer that state has.
            runtime.metrics.timeout(name, data.state, "skipped")
            return null
        }
        val now = now()
        val grace = timer.graceAfterDowntime?.takeIf { Duration.between(deadline, now) > timer.maxLateness }
        if (deadline.isAfter(now) || grace != null) {
            grace?.let { entity.stateDeadline = now.plus(it) }
            runtime.entityManager.flush()
            runtime.metrics.timeout(name, state.name, "extended")
            return null
        }
        // An IllegalTransitionException of an action is a failure of the whole transition: it must roll back, not drop the timer.
        attempt(entity, StateTimeout(state))?.let { refused ->
            log.warn("{}: the timer of {} for {} found no transition (refused by {}), the task is dropped", name, state, id, refused)
            runtime.metrics.timeout(name, state.name, "skipped")
            return data
        }
        runtime.metrics.timeout(name, state.name, "fired")
        return null
    }

    /**
     * The timer the entity has now, read under the lock of its row, so that a transition running at the same time either is seen here or
     * finds the task finished; null when there is none or it is the one that was [dropped].
     */
    internal fun nextTimer(id: UUID, dropped: StateTimeoutData?): Pair<Instant, StateTimeoutData>? {
        val entity = runtime.entityManager.find(entityClass, id, LockModeType.PESSIMISTIC_WRITE) ?: return null
        val deadline = entity.stateDeadline?.takeIf { definition.timers[entity.state] != null } ?: return null
        return (deadline to dataOf(entity)).takeIf { it.second != dropped }
    }

    private fun dataOf(entity: E) = StateTimeoutData(entity.state.name, entity.stateEnteredAt)

    private companion object {
        val log = LoggerFactory.getLogger(StateMachine::class.java)
    }
}
