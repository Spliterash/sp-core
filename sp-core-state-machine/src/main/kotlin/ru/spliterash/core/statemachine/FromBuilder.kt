package ru.spliterash.core.statemachine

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
