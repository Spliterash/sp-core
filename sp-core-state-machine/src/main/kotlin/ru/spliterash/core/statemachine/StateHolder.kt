package ru.spliterash.core.statemachine

/** The state of an entity under a machine: stored by the entity, changed only by the machine. */
interface StateHolder<S : Enum<S>> {
    /** Current state. */
    var state: S

    /** When the entity entered [state]. */
    var stateEnteredAt: java.time.Instant

    /** When the timer of [state] fires, or null when the state has no active timer. */
    var stateDeadline: java.time.Instant?
}
