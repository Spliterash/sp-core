package ru.spliterash.core.statemachine.tooling

import ru.spliterash.core.statemachine.MachineDefinition
import ru.spliterash.core.statemachine.StateTimeout
import java.time.Duration

/** The Mermaid `stateDiagram-v2` of a machine: what the build writes to `docs/state-machines/<Machine>.mmd`. */
object Mermaid {
    fun <E : Any, S : Enum<S>> render(definition: MachineDefinition<E, S>): String {
        val b = StringBuilder("stateDiagram-v2\n")
        b.append("  [*] --> ").append(definition.initial.name).append('\n')
        for (t in definition.transitions) for (from in t.from) {
            val timer = definition.timers[from]
            val label = StringBuilder()
            if (t.event == StateTimeout::class.java) {
                label.append("Timeout")
                timer?.let { label.append(" (").append(duration(it.after)).append(')') }
            } else {
                label.append(t.eventName)
                if (t.ignored) label.append(if (timer != null && timer.restartOn.any { it == t.event }) " (ignore, restarts timer)" else " (ignore)")
            }
            if (t.guards.isNotEmpty()) label.append(" [").append(t.guards.joinToString(", ") { it.name }).append(']')
            b.append("  ").append(from.name).append(" --> ").append((t.to ?: from).name).append(" : ").append(label).append('\n')
        }
        for (s in definition.terminal) b.append("  ").append(s.name).append(" --> [*]\n")
        return b.toString()
    }

    /** `30m`, `60s` as `1m`, `1h30m`: the largest units that divide the duration exactly, so the diagram does not change with rounding. */
    fun duration(d: Duration): String {
        var seconds = d.seconds
        if (seconds == 0L) return "0s"
        val b = StringBuilder()
        for ((unit, size) in listOf("d" to 86_400L, "h" to 3_600L, "m" to 60L, "s" to 1L)) {
            if (seconds >= size) { b.append(seconds / size).append(unit); seconds %= size }
        }
        return b.toString()
    }
}
