package ru.spliterash.core.graphql.api

import java.util.UUID

/** A custom operation of an entity or a global one, generated from an \`@Action\` function: the runtime calls it by [field]. */
abstract class ActionOperation(val field: String, val entity: String?, val transactional: Boolean = true, val inputMode: ActionInputMode = ActionInputMode.RAW) {
    /** Runs the action; \`id\` is null for a global action. */
    abstract fun invoke(id: UUID?, expectedVersion: Int?, args: Map<String, Any?>): Any
}
