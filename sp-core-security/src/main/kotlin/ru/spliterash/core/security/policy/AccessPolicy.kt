package ru.spliterash.core.security.policy

import jakarta.persistence.criteria.AbstractQuery
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Predicate
import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.annotations.GlobalPermission
import ru.spliterash.core.annotations.Permission
import ru.spliterash.core.security.principal.SecurityPrincipal

/**
 * The permissions of the current caller. Every check goes through a generated constant; nothing here looks at a role name.
 * [grant] and [predicate] are for queries (the condition becomes SQL), [allows] and [check] for one entity in memory.
 */
interface AccessPolicy {
    /** The caller's principal. */
    fun principal(): SecurityPrincipal

    /** What the caller's roles give for [permission]. */
    fun grant(permission: Permission): Access

    /** The permissions the caller has, with whether each one is conditional (for `me { permissions }`). */
    fun granted(): Map<String, Access>

    /** Whether the caller may do [permission] on this [entity]. */
    fun <T : Any> allows(permission: EntityPermission<T>, entity: T): Boolean

    /** Throws [PermissionDeniedException] unless [allows]. */
    fun <T : Any> check(permission: EntityPermission<T>, entity: T) {
        if (!allows(permission, entity)) throw denied(permission)
    }

    /** Throws unless the caller has the global [permission]. */
    fun check(permission: GlobalPermission) {
        if (grant(permission) == Access.None) throw denied(permission)
    }

    /** Throws unless some role gives [permission], whatever the condition: for a refusal before any data is read. */
    fun requireGrant(permission: Permission) {
        if (grant(permission) == Access.None) throw denied(permission)
    }

    /** Whether [permission] is granted without a condition. */
    fun isUnconditional(permission: Permission): Boolean = grant(permission) == Access.Unconditional

    /**
     * The predicate rows must satisfy for [permission]: null for an unconditional grant, a never-true predicate for none.
     * [joinAt] reuses the joins of the query.
     */
    fun predicate(
        permission: EntityPermission<*>,
        root: From<*, *>,
        cb: CriteriaBuilder,
        query: AbstractQuery<*>? = null,
        joinAt: ((List<String>) -> From<*, *>)? = null,
    ): Predicate?

    /** Whether a conditional [permission] can be decided on an entity without loading other rows: every path is a field of the entity or the id of a reference. */
    fun evaluableWithoutLoading(permission: Permission): Boolean

    /** The path every row allowed by [permission] holds the caller's own id at (`account.id`), or null when the condition does not require one. */
    fun ownerPath(permission: Permission): List<String>?

    /** The same policy for another caller (a subscription decides for the one who subscribed, on any thread). */
    fun forPrincipal(principal: SecurityPrincipal): AccessPolicy

    /** An exception for a refusal of [permission] to the current caller. */
    fun denied(permission: Permission): PermissionDeniedException = PermissionDeniedException(permission, principal().anonymous)
}
