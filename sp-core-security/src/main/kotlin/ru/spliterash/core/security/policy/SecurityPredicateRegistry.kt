package ru.spliterash.core.security.policy

/** Lookup of all registered custom [SecurityPredicate] beans by `(entity, name)`. */
class SecurityPredicateRegistry(registrations: List<SecurityPredicateRegistration> = emptyList()) {
    private val byKey: Map<Pair<String, String>, SecurityPredicate<Any>>

    init {
        val map = LinkedHashMap<Pair<String, String>, SecurityPredicate<Any>>()
        for (r in registrations) {
            val key = r.entity to r.name
            @Suppress("UNCHECKED_CAST")
            val prev = map.put(key, r.predicate as SecurityPredicate<Any>)
            check(prev == null) { "Duplicate @ApiSecurityPredicate '${r.name}' on '${r.entity}'" }
        }
        byKey = map
    }

    fun get(entity: String, name: String): SecurityPredicate<Any> =
        byKey[entity to name] ?: error("Security predicate '${entity}.${name}' is referenced by the compiled policy but has no registered SecurityPredicate bean")

    /** Fails startup when the compiled role policy references a custom predicate that has no bean in the context. */
    fun verify(policy: CompiledPolicy) {
        val missing = LinkedHashSet<String>()
        for (role in policy.roles.values) {
            for (grant in role.grants.values) {
                if (grant is Grant.AnyOf) {
                    for (node in grant.conditions) {
                        for (p in node.predicates()) {
                            if ((p.entity to p.name) !in byKey) missing += "${p.entity}.${p.name}"
                        }
                    }
                }
            }
        }
        check(missing.isEmpty()) {
            "The compiled permission policy references custom security predicate(s) with no Spring bean: ${missing.sorted().joinToString()}"
        }
    }

    companion object {
        val EMPTY = SecurityPredicateRegistry()
    }
}
