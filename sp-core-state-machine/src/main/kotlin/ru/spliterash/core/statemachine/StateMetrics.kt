package ru.spliterash.core.statemachine

import io.micrometer.core.instrument.MeterRegistry

/** `sp.state.*` metrics; every tag value is a name from the code (a machine, an event class, an enum constant), so the set is finite. */
class StateMetrics(private val registry: MeterRegistry?) {
    fun transition(machine: String, event: String, from: String, to: String) {
        registry?.counter("sp.state.transitions", "machine", machine, "event", event, "from", from, "to", to)?.increment()
    }

    fun illegal(machine: String, event: String, from: String) {
        registry?.counter("sp.state.illegal", "machine", machine, "event", event, "from", from)?.increment()
    }

    /** [outcome] is `fired`, `skipped` or `extended`. */
    fun timeout(machine: String, state: String, outcome: String) {
        registry?.counter("sp.state.timeouts", "machine", machine, "state", state, "outcome", outcome)?.increment()
    }
}
