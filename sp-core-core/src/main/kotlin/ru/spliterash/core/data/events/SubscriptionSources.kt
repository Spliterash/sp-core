package ru.spliterash.core.data.events

import java.util.concurrent.ConcurrentHashMap

/** The entity types that have subscribers (filled from the GraphQL schema); changes of other types are not published at all. */
class SubscriptionSources {
    private val types = ConcurrentHashMap.newKeySet<String>()

    fun register(vararg entityTypes: String) {
        types += entityTypes
    }

    fun contains(entityType: String) = entityType in types
}
