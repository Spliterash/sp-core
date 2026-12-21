package ru.spliterash.core.graphql

class PageInfoValue(private val next: Boolean, private val previous: Boolean, val startText: String?, val endText: String?) : graphql.relay.PageInfo {
    override fun getStartCursor(): graphql.relay.ConnectionCursor? = startText?.let { graphql.relay.DefaultConnectionCursor(it) }
    override fun getEndCursor(): graphql.relay.ConnectionCursor? = endText?.let { graphql.relay.DefaultConnectionCursor(it) }
    override fun isHasPreviousPage(): Boolean = previous
    override fun isHasNextPage(): Boolean = next
}
