package ru.spliterash.core.statemachine

import java.time.Instant

/** What a timer run decided: forget the task, or run it again at [at] for the state entered at [enteredAt]. */
internal sealed interface TimerOutcome {
    data object Remove : TimerOutcome
    data class Reschedule(val at: Instant, val data: StateTimeoutData) : TimerOutcome
}
