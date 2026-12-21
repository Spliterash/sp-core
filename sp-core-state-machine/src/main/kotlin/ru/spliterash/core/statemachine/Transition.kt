package ru.spliterash.core.statemachine

/** One declared transition. [to] is null for `ignore()`. */
class Transition<E : Any, S : Enum<S>>(val event: Class<out StateEvent>, val from: Set<S>, val to: S?) {
    internal val guardList = ArrayList<Guard<E>>()
    internal var actionFn: ((Ctx<E, StateEvent>) -> Unit)? = null

    val guards: List<Guard<E>> get() = guardList
    val action: ((Ctx<E, StateEvent>) -> Unit)? get() = actionFn
    val ignored: Boolean get() = to == null
    val eventName: String get() = event.simpleName
}
