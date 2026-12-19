package ru.spliterash.core.statemachine

import java.time.Duration
import kotlin.reflect.KClass
import kotlin.time.toJavaDuration

/** The state of an entity under a machine: stored by the entity, changed only by the machine. */
interface StateHolder<S : Enum<S>> {
    /** Current state. */
    var state: S

    /** When the entity entered [state]. */
    var stateEnteredAt: java.time.Instant

    /** When the timer of [state] fires, or null when the state has no active timer. */
    var stateDeadline: java.time.Instant?
}

/** An event a machine can handle: a Kotlin class (an object, or a data class with the data of the event). */
interface StateEvent

/** The built-in event of a state timer; the machine declares ordinary transitions for it. */
class StateTimeout(val state: Enum<*>) : StateEvent {
    override fun toString() = "StateTimeout($state)"
}

/** What a guard or an action sees. */
class Ctx<E : Any, Ev : StateEvent>(val entity: E, val event: Ev)

/** A named condition of a transition; the name is what a refusal and a diagram show. */
class Guard<E : Any>(val name: String, val test: (Ctx<E, StateEvent>) -> Boolean)

/** One declared transition. [to] is null for `ignore()`. */
class Transition<E : Any, S : Enum<S>>(val event: Class<out StateEvent>, val from: Set<S>, val to: S?) {
    internal val guardList = ArrayList<Guard<E>>()
    internal var actionFn: ((Ctx<E, StateEvent>) -> Unit)? = null

    val guards: List<Guard<E>> get() = guardList
    val action: ((Ctx<E, StateEvent>) -> Unit)? get() = actionFn
    val ignored: Boolean get() = to == null
    val eventName: String get() = event.simpleName
}

/** The timer of a state: [after] since entering, extended by [restartOn] events, with an optional delay after downtime. */
class StateTimer<S : Enum<S>>(
    val state: S,
    val after: Duration,
    val restartOn: Set<Class<out StateEvent>>,
    val graceAfterDowntime: Duration?,
    val maxLateness: Duration,
)

/** The table of a machine: pure data, built by [StateMachine.machine]. */
class MachineDefinition<E : Any, S : Enum<S>>(
    val initial: S,
    val terminal: Set<S>,
    val transitions: List<Transition<E, S>>,
    val timers: Map<S, StateTimer<S>>,
) {
    /** Every constant of the state enum. */
    val states: List<S> get() = initial.declaringJavaClass.enumConstants.toList()
}

@DslMarker
annotation class MachineDsl

/** The DSL of `define()`: initial and terminal states, transitions per event, timers. */
@MachineDsl
class MachineBuilder<E : Any, S : Enum<S>> {
    private var initial: S? = null
    private var terminal: Set<S> = emptySet()
    private val transitions = ArrayList<Transition<E, S>>()
    private val timers = LinkedHashMap<S, StateTimer<S>>()

    /** The state of a new entity. */
    fun initial(state: S) {
        initial = state
    }

    /** States that need no outgoing transition. */
    fun terminal(vararg states: S) {
        terminal = states.toCollection(LinkedHashSet())
    }

    /** Transitions for the event [Ev], checked in the order they are declared. */
    inline fun <reified Ev : StateEvent> on(noinline block: EventBuilder<E, S, Ev>.() -> Unit) = on(Ev::class.java, block)

    fun <Ev : StateEvent> on(type: Class<Ev>, block: EventBuilder<E, S, Ev>.() -> Unit) {
        EventBuilder<E, S, Ev>(type) { transitions += it }.block()
    }

    /**
     * A timer of [state]: [StateTimeout] after [after] since entering it. Events in [restartOn] move the deadline to now + [after];
     * [graceAfterDowntime] is the new period after a timer that was [maxLateness] late (the backend was down).
     */
    fun timeout(
        state: S,
        after: kotlin.time.Duration,
        restartOn: List<KClass<out StateEvent>> = emptyList(),
        graceAfterDowntime: kotlin.time.Duration? = null,
        maxLateness: kotlin.time.Duration = kotlin.time.Duration.parse("30s"),
    ) {
        require(state !in timers) { "the timer of $state is declared twice" }
        timers[state] = StateTimer(state, after.toJavaDuration(), restartOn.map { it.java }.toCollection(LinkedHashSet()), graceAfterDowntime?.toJavaDuration(), maxLateness.toJavaDuration())
    }

    internal fun build() = MachineDefinition(
        initial ?: error("initial(state) is not declared"),
        terminal,
        transitions.toList(),
        timers,
    )
}

/** The transitions of one event. */
@MachineDsl
class EventBuilder<E : Any, S : Enum<S>, Ev : StateEvent>(private val type: Class<Ev>, private val sink: (Transition<E, S>) -> Unit) {
    /** The states the transition applies to. */
    fun from(vararg states: S) = FromBuilder<E, S, Ev>(type, states.toCollection(LinkedHashSet()), sink)
}

@MachineDsl
class FromBuilder<E : Any, S : Enum<S>, Ev : StateEvent>(
    private val type: Class<Ev>,
    private val from: Set<S>,
    private val sink: (Transition<E, S>) -> Unit,
) {
    /** Moves the entity to [to]. */
    fun goto(to: S): TransitionBuilder<E, S, Ev> = TransitionBuilder<E, S, Ev>(Transition(type, from, to)).also { sink(it.transition) }

    /** The event is accepted and nothing happens (a repeated notification). */
    fun ignore(): TransitionBuilder<E, S, Ev> = TransitionBuilder<E, S, Ev>(Transition(type, from, null)).also { sink(it.transition) }
}

@MachineDsl
class TransitionBuilder<E : Any, S : Enum<S>, Ev : StateEvent>(internal val transition: Transition<E, S>) {
    /** A named condition; all conditions of a transition are checked in the order they are declared, up to the first false one. */
    @Suppress("UNCHECKED_CAST")
    fun given(name: String, test: (Ctx<E, Ev>) -> Boolean): TransitionBuilder<E, S, Ev> = apply {
        transition.guardList += Guard(name) { test(it as Ctx<E, Ev>) }
    }

    /** Runs in the transaction of the event, after the state changed. */
    @Suppress("UNCHECKED_CAST")
    fun then(action: (Ctx<E, Ev>) -> Unit): TransitionBuilder<E, S, Ev> = apply {
        check(!transition.ignored) { "an ignored event has no action" }
        val previous = transition.actionFn
        transition.actionFn = { ctx -> previous?.invoke(ctx); action(ctx as Ctx<E, Ev>) }
    }
}
