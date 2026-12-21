package ru.spliterash.core.statemachine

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
