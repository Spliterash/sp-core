package ru.spliterash.core.security.policy

import jakarta.persistence.criteria.AbstractQuery
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Predicate
import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.annotations.Permission
import ru.spliterash.core.security.principal.CurrentPrincipal
import ru.spliterash.core.security.principal.SecurityPrincipal
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

/** The policy built from the compiled roles. Merged grants are cached per set of roles. */
class RolePolicyAccess(
    private val policy: CompiledPolicy,
    private val accessor: () -> EntityAccessor,
    private val clock: Clock,
    private val principals: () -> SecurityPrincipal = CurrentPrincipal::get,
    private val cache: ConcurrentHashMap<Set<String>, Map<String, Access>> = ConcurrentHashMap(),
    private val predicates: SecurityPredicateRegistry = SecurityPredicateRegistry.EMPTY,
) : AccessPolicy {
    override fun forPrincipal(principal: SecurityPrincipal): AccessPolicy = RolePolicyAccess(policy, accessor, clock, { principal }, cache, predicates)

    override fun evaluableWithoutLoading(permission: Permission): Boolean = when (val access = grant(permission)) {
        is Access.Conditional -> access.conditions.all { node ->
            node.paths().all { it.segments.size == 1 || (it.segments.size == 2 && it.segments.last() == "id") } &&
                node.predicates().all { it.path.isEmpty() && predicates.get(it.entity, it.name).evaluableWithoutLoading }
        }
        else -> true
    }

    override fun ownerPath(permission: Permission): List<String>? {
        val condition = (grant(permission) as? Access.Conditional)?.conditions?.singleOrNull() ?: return null
        return (if (condition is And) condition.items else listOf(condition)).filterIsInstance<Cmp>()
            .filter { it.op == CmpOp.EQ && VarOperand(Variable.CURRENT_ACCOUNT_ID) in listOf(it.left, it.right) }
            .firstNotNullOfOrNull { cmp -> listOf(cmp.left, cmp.right).filterIsInstance<PathOperand>().firstOrNull()?.segments }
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
                val ctx = EvalContext(principal.accountId, clock.instant(), accessor(), principal, predicates)
                access.conditions.any { Evaluator.allows(it, entity, ctx) }
            }
        }
    }

    override fun predicate(permission: EntityPermission<*>, root: From<*, *>, cb: CriteriaBuilder, query: AbstractQuery<*>?, joinAt: ((List<String>) -> From<*, *>)?): Predicate? {
        val principal = principal()
        return when (val access = merged(principal)[permission.key] ?: Access.None) {
            Access.None -> cb.disjunction()
            Access.Unconditional -> null
            is Access.Conditional -> {
                val compiler = if (joinAt == null) CriteriaCompiler(cb, root, principal.accountId, clock.instant(), query = query, principal = principal, predicates = predicates)
                else CriteriaCompiler(cb, root, principal.accountId, clock.instant(), joinAt, query = query, principal = principal, predicates = predicates)
                cb.or(*access.conditions.map(compiler::compile).toTypedArray())
            }
        }
    }

    /** Fails the start when the roles were compiled against another catalog than the code has, or reference an unregistered custom predicate. */
    fun verify(catalog: PermissionCatalog) {
        check(policy.catalogHash == catalog.hash) {
            "The permission policy in the manifest was built for another permission catalog (manifest ${policy.catalogHash.take(12)}, code ${catalog.hash.take(12)}): the manifest is stale, run the build (spCoreAssembleSchema) again"
        }
        predicates.verify(policy)
    }
}
