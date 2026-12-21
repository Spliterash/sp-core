package ru.spliterash.core.graphql.query

/** The arguments of a connection field. */
class PageArgs(
    val filter: Map<String, Any?>?,
    val orderBy: List<Map<String, Any?>>,
    val first: Int?,
    val after: String?,
    val last: Int?,
    val before: String?,
    val offset: Int?,
    val limit: Int?,
) {
    val hasCursor get() = after != null || before != null || offset != null

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun of(arguments: Map<String, Any?>) = PageArgs(
            arguments["filter"] as Map<String, Any?>?, (arguments["orderBy"] as List<Map<String, Any?>>?).orEmpty(),
            arguments["first"] as Int?, arguments["after"] as String?, arguments["last"] as Int?, arguments["before"] as String?,
            arguments["offset"] as Int?, arguments["limit"] as Int?,
        )
    }
}
