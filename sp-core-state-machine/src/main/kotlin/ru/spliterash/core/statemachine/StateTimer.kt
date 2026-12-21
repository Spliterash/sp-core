package ru.spliterash.core.statemachine

import java.time.Duration

/** The timer of a state: [after] since entering, extended by [restartOn] events, with an optional delay after downtime. */
class StateTimer<S : Enum<S>>(
    val state: S,
    val after: Duration,
    val restartOn: Set<Class<out StateEvent>>,
    val graceAfterDowntime: Duration?,
    val maxLateness: Duration,
)
