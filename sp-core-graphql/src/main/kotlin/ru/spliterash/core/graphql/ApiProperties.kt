package ru.spliterash.core.graphql

import org.springframework.boot.context.properties.ConfigurationProperties

/** `sp-core.graphql.*`: limits of the GraphQL API. */
@ConfigurationProperties("sp-core.graphql")
class ApiProperties {
    /** Deepest selection a query may have. */
    var maxDepth: Int = 12

    /** Largest complexity of a query (a connection multiplies the complexity of its node by its page size). */
    var maxComplexity: Int = 20_000

    /** Page size when the client sends none. */
    var defaultPageSize: Int = 20

    /** Largest page the client may ask for; more is an error, not a cut. */
    var maxPageSize: Int = 1000

    /** How deep to-one references are loaded with a join of the list query; deeper ones go through a DataLoader. */
    var fetchJoinDepth: Int = 3

    var bulk: Bulk = Bulk()

    class Bulk {
        /** Largest number of elements of one bulk operation. */
        var maxItems: Int = 500
    }
}
