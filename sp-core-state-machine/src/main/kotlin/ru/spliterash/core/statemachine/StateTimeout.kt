package ru.spliterash.core.statemachine

/** The built-in event of a state timer; the machine declares ordinary transitions for it. */
class StateTimeout(val state: Enum<*>) : StateEvent {
    override fun toString() = "StateTimeout($state)"
}
