package ru.spliterash.core.graphql.query

import ru.spliterash.core.security.policy.Tri
import java.util.UUID

/**
 * A client filter compiled for one entity in memory, with the semantics of the SQL the same filter becomes.
 *
 * @property ids the ids a matching entity must hold at a path (`account.id`): what a subscription is routed by.
 */
internal class EntityMatcher(val ids: Map<List<String>, Set<UUID>>, private val test: (Any?) -> Tri) {
    fun matches(entity: Any): Boolean = test(entity) == Tri.TRUE
}
