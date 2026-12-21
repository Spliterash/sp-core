package ru.spliterash.core.graphql.api

/** The custom connections generated from one `Connections` class. */
interface CustomConnectionProvider {
    val connections: List<CustomConnection>
}
