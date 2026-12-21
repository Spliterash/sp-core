package ru.spliterash.core.graphql

import ru.spliterash.core.graphql.query.PageData

/** A connection of the response; the page and the total are read when a field of them is requested. */
class ConnectionValue(private val page: () -> PageData<Any>, private val total: () -> Long, val countLoader: Pair<String, RelationKey>? = null) : graphql.relay.Connection<Any> {
    private val data by lazy { page() }

    override fun getEdges(): List<graphql.relay.Edge<Any>> = data.items.mapIndexed { i, node -> ConnectionEdge(data.cursors[i], node) }
    val nodes get() = data.items
    override fun getPageInfo(): graphql.relay.PageInfo = PageInfoValue(data.hasNext, data.hasPrevious, data.cursors.firstOrNull(), data.cursors.lastOrNull())
    fun totalCount(): Long = total()

}
