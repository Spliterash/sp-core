package ru.spliterash.core.statemachine

import java.time.Duration
import kotlin.reflect.KClass
import kotlin.time.toJavaDuration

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
