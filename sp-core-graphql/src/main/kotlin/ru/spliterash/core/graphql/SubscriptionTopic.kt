package ru.spliterash.core.graphql

import ru.spliterash.core.graphql.api.ApiDescriptor
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The open subscriptions of one entity, indexed by the ids they are limited to: a change looks only at those it can concern. */
internal class SubscriptionTopic(val descriptor: ApiDescriptor<Any>) {
    private val everything = ConcurrentHashMap.newKeySet<EntitySubscriber>()
    private val byPath = ConcurrentHashMap<List<String>, ConcurrentHashMap<UUID, MutableSet<EntitySubscriber>>>()

    @Volatile
    private var closed = false

    fun add(subscriber: EntitySubscriber) {
        if (subscriber.path == null) everything += subscriber
        else {
            val index = byPath.computeIfAbsent(subscriber.path) { ConcurrentHashMap() }
            for (id in subscriber.ids) index.compute(id) { _, set -> (set ?: ConcurrentHashMap.newKeySet()).also { it += subscriber } }
        }
        if (closed) subscriber.lagged()
    }

    fun remove(subscriber: EntitySubscriber) {
        everything -= subscriber
        val index = byPath[subscriber.path ?: return] ?: return
        for (id in subscriber.ids) index.computeIfPresent(id) { _, set -> set.also { it -= subscriber }.takeIf { it.isNotEmpty() } }
    }

    fun isEmpty(): Boolean = everything.isEmpty() && byPath.values.all { it.isEmpty() }

    /** Those a change of an entity can concern; [idAt] reads the id the entity holds at a path. */
    fun candidates(idAt: (List<String>) -> UUID?): Set<EntitySubscriber> {
        val out = LinkedHashSet(everything)
        for ((path, index) in byPath) if (index.isNotEmpty()) idAt(path)?.let { index[it] }?.let(out::addAll)
        return out
    }

    /** Events were lost for everybody. */
    fun close() {
        closed = true
        (everything + byPath.values.flatMap { it.values }.flatten()).forEach(EntitySubscriber::lagged)
    }
}
