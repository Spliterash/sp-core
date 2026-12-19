package ru.spliterash.core.gradle.analysis

import groovy.json.JsonSlurper

/** `@stateMachine(name, initial, terminal)` on the state field of every entity that has a machine, from the summary the export wrote. */
internal object StateMachineDirectives {
    const val DEFINITION = "directive @stateMachine(name: String!, initial: String!, terminal: [String!]!) on FIELD_DEFINITION"

    fun read(summary: String?): DirectivesM {
        if (summary.isNullOrBlank()) return DirectivesM.NONE
        @Suppress("UNCHECKED_CAST")
        val rows = JsonSlurper().parseText(summary) as List<Map<String, Any?>>
        if (rows.isEmpty()) return DirectivesM.NONE
        val applications = rows.map { r ->
            @Suppress("UNCHECKED_CAST")
            val terminal = (r["terminal"] as List<String>).joinToString(", ") { "\"$it\"" }
            "${r["entity"]}.state" to "@stateMachine(name: \"${r["machine"]}\", initial: \"${r["initial"]}\", terminal: [$terminal])"
        }
        return DirectivesM(listOf(DEFINITION), applications)
    }
}
