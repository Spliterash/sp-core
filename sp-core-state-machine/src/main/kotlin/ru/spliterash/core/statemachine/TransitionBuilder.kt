package ru.spliterash.core.statemachine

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
