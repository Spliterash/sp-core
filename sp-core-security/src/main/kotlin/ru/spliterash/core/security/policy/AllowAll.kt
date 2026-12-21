package ru.spliterash.core.security.policy

import jakarta.persistence.criteria.AbstractQuery
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Predicate
import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.annotations.Permission
import ru.spliterash.core.security.principal.SecurityPrincipal

/** Allows everything: for tests of code that has nothing to do with permissions. */
object AllowAll : AccessPolicy {
    override fun principal() = SecurityPrincipal.ANONYMOUS
    override fun evaluableWithoutLoading(permission: Permission) = true
    override fun ownerPath(permission: Permission): List<String>? = null
    override fun forPrincipal(principal: SecurityPrincipal): AccessPolicy = this
    override fun grant(permission: Permission): Access = Access.Unconditional
    override fun granted(): Map<String, Access> = emptyMap()
    override fun <T : Any> allows(permission: EntityPermission<T>, entity: T) = true
    override fun predicate(permission: EntityPermission<*>, root: From<*, *>, cb: CriteriaBuilder, query: AbstractQuery<*>?, joinAt: ((List<String>) -> From<*, *>)?): Predicate? = null
}
