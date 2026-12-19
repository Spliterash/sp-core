package ru.spliterash.core.security.policy

import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Predicate
import org.springframework.security.access.AccessDeniedException
import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.annotations.GlobalPermission
import ru.spliterash.core.annotations.Permission
import ru.spliterash.core.security.principal.CurrentPrincipal
import ru.spliterash.core.security.principal.SecurityPrincipal
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

/**
 * A refusal. [permission] is the catalog key the client sees in `extensions.permission`; [anonymous] decides between
 * `UNAUTHORIZED` (no caller) and `FORBIDDEN`.
 */
class PermissionDeniedException(val permission: Permission, val anonymous: Boolean) : AccessDeniedException("${permission.key} is not allowed")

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
    fun predicate(permission: EntityPermission<*>, root: From<*, *>, cb: CriteriaBuilder, joinAt: ((List<String>) -> From<*, *>)? = null): Predicate?

    /** Whether a conditional [permission] can be decided on an entity without loading other rows: every path is a field of the entity or the id of a reference. */
    fun evaluableWithoutLoading(permission: Permission): Boolean

    /** The same policy for another caller (a subscription decides for the one who subscribed, on any thread). */
    fun forPrincipal(principal: SecurityPrincipal): AccessPolicy

    /** An exception for a refusal of [permission] to the current caller. */
    fun denied(permission: Permission): PermissionDeniedException = PermissionDeniedException(permission, principal().anonymous)
}

/** Allows everything: for tests of code that has nothing to do with permissions. */
object AllowAll : AccessPolicy {
    override fun principal() = SecurityPrincipal.ANONYMOUS
    override fun evaluableWithoutLoading(permission: Permission) = true
    override fun forPrincipal(principal: SecurityPrincipal): AccessPolicy = this
    override fun grant(permission: Permission): Access = Access.Unconditional
    override fun granted(): Map<String, Access> = emptyMap()
    override fun <T : Any> allows(permission: EntityPermission<T>, entity: T) = true
    override fun predicate(permission: EntityPermission<*>, root: From<*, *>, cb: CriteriaBuilder, joinAt: ((List<String>) -> From<*, *>)?): Predicate? = null
}

/** The policy built from the compiled roles. Merged grants are cached per set of roles. */
class RolePolicyAccess(
    private val policy: CompiledPolicy,
    private val accessor: () -> EntityAccessor,
    private val clock: Clock,
    private val principals: () -> SecurityPrincipal = CurrentPrincipal::get,
    private val cache: ConcurrentHashMap<Set<String>, Map<String, Access>> = ConcurrentHashMap(),
) : AccessPolicy {
    override fun forPrincipal(principal: SecurityPrincipal): AccessPolicy = RolePolicyAccess(policy, accessor, clock, { principal }, cache)

    override fun evaluableWithoutLoading(permission: Permission): Boolean = when (val access = grant(permission)) {
        is Access.Conditional -> access.conditions.all { node -> node.paths().all { it.segments.size == 1 || (it.segments.size == 2 && it.segments.last() == "id") } }
        else -> true
    }

    override fun principal(): SecurityPrincipal = principals()

    private fun merged(principal: SecurityPrincipal): Map<String, Access> =
        cache.computeIfAbsent(setOf(CompiledPolicy.ANONYMOUS) + principal.roles) { policy.merge(it) }

    override fun grant(permission: Permission): Access = merged(principal())[permission.key] ?: Access.None

    override fun granted(): Map<String, Access> = merged(principal())

    override fun <T : Any> allows(permission: EntityPermission<T>, entity: T): Boolean {
        val principal = principal()
        return when (val access = merged(principal)[permission.key] ?: Access.None) {
            Access.None -> false
            Access.Unconditional -> true
            is Access.Conditional -> {
                val ctx = EvalContext(principal.accountId, clock.instant(), accessor())
                access.conditions.any { Evaluator.allows(it, entity, ctx) }
            }
        }
    }

    override fun predicate(permission: EntityPermission<*>, root: From<*, *>, cb: CriteriaBuilder, joinAt: ((List<String>) -> From<*, *>)?): Predicate? {
        val principal = principal()
        return when (val access = merged(principal)[permission.key] ?: Access.None) {
            Access.None -> cb.disjunction()
            Access.Unconditional -> null
            is Access.Conditional -> {
                val compiler = if (joinAt == null) CriteriaCompiler(cb, root, principal.accountId, clock.instant()) else CriteriaCompiler(cb, root, principal.accountId, clock.instant(), joinAt)
                cb.or(*access.conditions.map(compiler::compile).toTypedArray())
            }
        }
    }

    /** Fails the start when the roles were compiled against another catalog than the code has. */
    fun verify(catalog: PermissionCatalog) {
        check(policy.catalogHash == catalog.hash) {
            "The permission policy in the manifest was built for another permission catalog (manifest ${policy.catalogHash.take(12)}, code ${catalog.hash.take(12)}): the manifest is stale, run the build (spCoreAssembleSchema) again"
        }
    }
}
