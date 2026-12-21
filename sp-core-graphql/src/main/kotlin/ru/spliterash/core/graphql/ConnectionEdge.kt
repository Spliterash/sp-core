package ru.spliterash.core.graphql

/** Implements the relay types only so that Spring GraphQL passes the value through its own connection adaptation untouched. */
class ConnectionEdge(val cursorText: String?, private val item: Any) : graphql.relay.Edge<Any> {
    override fun getNode(): Any = item
    override fun getCursor(): graphql.relay.ConnectionCursor = graphql.relay.DefaultConnectionCursor(cursorText ?: "")
}
