package ru.spliterash.core.graphql

/** The context key under which the snapshots of a history are remembered, so their closed fields are held to the stricter rule. */
internal const val HISTORY_SNAPSHOTS = "spcore.historySnapshots"

internal fun graphql.schema.idl.RuntimeWiring.Builder.typeOf(name: String, block: (graphql.schema.idl.TypeRuntimeWiring.Builder) -> Unit) {
    type(name) { block(it); it }
}
