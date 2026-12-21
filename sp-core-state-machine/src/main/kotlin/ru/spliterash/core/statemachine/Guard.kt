package ru.spliterash.core.statemachine

/** A named condition of a transition; the name is what a refusal and a diagram show. */
class Guard<E : Any>(val name: String, val test: (Ctx<E, StateEvent>) -> Boolean)
