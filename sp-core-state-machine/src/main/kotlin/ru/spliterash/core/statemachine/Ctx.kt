package ru.spliterash.core.statemachine

/** What a guard or an action sees. */
class Ctx<E : Any, Ev : StateEvent>(val entity: E, val event: Ev)
