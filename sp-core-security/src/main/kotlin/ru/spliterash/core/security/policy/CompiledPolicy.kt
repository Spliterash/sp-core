package ru.spliterash.core.security.policy

import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/** The roles the build compiled from the role files, and the hash of the permission catalog they were checked against. */
class CompiledPolicy(val catalogHash: String, roles: List<RolePolicy>) {
    val roles: Map<String, RolePolicy> = roles.associateBy { it.name }

    /** The role names of [names] together with everything they extend; names the policy does not know are ignored. */
    fun closure(names: Collection<String>): Set<String> {
        val out = LinkedHashSet<String>()
        val stack = ArrayDeque(names)
        while (stack.isNotEmpty()) {
            val role = roles[stack.removeLast()] ?: continue
            if (out.add(role.name)) stack.addAll(role.extends)
        }
        return out
    }

    /** Roles OR together; an unconditional grant absorbs the conditional ones. */
    fun merge(names: Collection<String>): Map<String, Access> {
        val unconditional = HashSet<String>()
        val conditions = LinkedHashMap<String, MutableList<Node>>()
        for (role in closure(names)) for ((key, grant) in roles.getValue(role).grants) {
            when (grant) {
                Grant.Unconditional -> unconditional += key
                is Grant.AnyOf -> conditions.getOrPut(key) { ArrayList() } += grant.conditions
            }
        }
        val out = LinkedHashMap<String, Access>()
        for (key in unconditional) out[key] = Access.Unconditional
        for ((key, list) in conditions) if (key !in out) out[key] = Access.Conditional(list.distinct())
        return out
    }

    companion object {
        const val ANONYMOUS = "anonymous"

        /** Reads the `policy` object of the manifest. */
        fun fromJson(j: JsonNode): CompiledPolicy = CompiledPolicy(
            j.get("catalogHash").asString(),
            j.get("roles").iterator().asSequence().toList().map { role ->
                RolePolicy(
                    role.get("name").asString(),
                    role.get("extends").iterator().asSequence().map { it.asString() }.toList(),
                    role.get("grants").iterator().asSequence().associate { g ->
                        g.get("key").asString() to if (g.get("conditions") == null) Grant.Unconditional else Grant.AnyOf(g.get("conditions").iterator().asSequence().map(AstJson::node).toList())
                    },
                )
            },
        )

        fun fromManifest(text: String, mapper: JsonMapper = JsonMapper.builder().build()): CompiledPolicy? =
            mapper.readTree(text).get("policy")?.takeUnless { it.isNull }?.let(::fromJson)
    }
}
