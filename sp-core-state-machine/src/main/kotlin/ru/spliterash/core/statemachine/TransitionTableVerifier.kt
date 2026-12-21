package ru.spliterash.core.statemachine

/** Checks a table of transitions; the same code runs at startup, in the build and in the diagram export. */
object TransitionTableVerifier {
    /** Every problem of the machine [name], each naming the machine and the state. */
    fun <E : Any, S : Enum<S>> verify(name: String, definition: MachineDefinition<E, S>): List<String> {
        val problems = ArrayList<String>()
        fun problem(text: String) { problems += "$name: $text" }
        val d = definition
        val reachable = LinkedHashSet<S>().also { it += d.initial }
        var grew = true
        while (grew) {
            grew = false
            for (t in d.transitions) if (t.to != null && t.from.any { it in reachable } && reachable.add(t.to)) grew = true
        }
        for (s in d.states) {
            if (s !in reachable) problem("state $s is unreachable from the initial state ${d.initial}")
            val outgoing = d.transitions.any { t -> s in t.from && t.to != null }
            if (s in d.terminal && outgoing) problem("terminal state $s has an outgoing transition")
            if (s !in d.terminal && !outgoing && s in reachable) problem("dead end: state $s is not terminal and has no outgoing transition")
        }
        // A transition without guards takes every event of its sources: a later one for the same event and source never runs.
        val byEvent = d.transitions.groupBy { it.event }
        for ((event, list) in byEvent) {
            for ((i, t) in list.withIndex()) for (earlier in list.subList(0, i)) {
                if (earlier.guards.isEmpty()) {
                    val shadowed = t.from.filter { it in earlier.from }
                    if (shadowed.isNotEmpty()) problem("transition of ${event.simpleName} from ${shadowed.joinToString()} to ${t.to ?: "ignore"} is shadowed by an earlier transition without conditions")
                }
            }
        }
        for ((state, timer) in d.timers) {
            if (state in d.terminal) problem("timer on terminal state $state")
            else if (state !in reachable) problem("timer on unreachable state $state")
            if (d.transitions.none { it.event == StateTimeout::class.java && state in it.from }) problem("state $state has a timer but no transition for StateTimeout")
            if (d.transitions.any { it.event == StateTimeout::class.java && state in it.from && it.to == null }) problem("state $state ignores its own StateTimeout: the timer would fire again at once, forever")
        }
        return problems
    }
}
