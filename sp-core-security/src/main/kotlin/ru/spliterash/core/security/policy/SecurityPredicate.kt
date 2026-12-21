package ru.spliterash.core.security.policy

import jakarta.persistence.criteria.AbstractQuery
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Predicate
import ru.spliterash.core.security.principal.SecurityPrincipal
import java.time.Instant

/**
 * Custom named security predicate for [E], declared with `@ApiSecurityPredicate` and referenced by name in
 * role policy files (for example `active`, `lootbox.active`, or `active and account.id == $currentAccountId`).
 *
 * [toPredicate] is used for SQL queries (lists, connections, search) and [matches] for a loaded entity in memory;
 * both must agree.
 */
public interface SecurityPredicate<E : Any> {
    /** SQL predicate on [root] (the entity or a LEFT-joined to-one reference). [query] supports creating subqueries. */
    public fun toPredicate(
        root: From<*, *>,
        query: AbstractQuery<*>,
        cb: CriteriaBuilder,
        principal: SecurityPrincipal,
        now: Instant,
    ): Predicate

    /** In-memory check on a loaded [entity]; must agree with [toPredicate]. */
    public fun matches(entity: E, principal: SecurityPrincipal, now: Instant): Boolean

    /**
     * Whether [matches] only reads already-loaded columns or direct FK ids of the entity without touching lazy relations
     * or querying the database. Keep `false` (default) when [matches] executes queries or walks lazy references so
     * reference loading routes through the SQL batch loader.
     */
    public val evaluableWithoutLoading: Boolean get() = false
}
