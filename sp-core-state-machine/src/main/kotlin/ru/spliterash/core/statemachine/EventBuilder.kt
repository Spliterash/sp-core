package ru.spliterash.core.statemachine

/** The transitions of one event. */
@MachineDsl
class EventBuilder<E : Any, S : Enum<S>, Ev : StateEvent>(private val type: Class<Ev>, private val sink: (Transition<E, S>) -> Unit) {
    /** The states the transition applies to. */
    fun from(vararg states: S) = FromBuilder<E, S, Ev>(type, states.toCollection(LinkedHashSet()), sink)
}
