package ru.spliterash.core.security.policy

import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.annotations.GlobalPermission
import ru.spliterash.core.annotations.Permission
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.security.MessageDigest

/** What a role gives for one permission: everything, or the rows (or states) where one of the conditions holds. */
sealed interface Grant {
    data object Unconditional : Grant

    data class AnyOf(val conditions: List<Node>) : Grant
}

/** The decision for the current caller on one permission. */
sealed interface Access {
    /** Nothing is granted. */
    data object None : Access

    /** Every row (or state) is allowed. */
    data object Unconditional : Access

    /** The caller is allowed where at least one of [conditions] holds. */
    class Conditional(val conditions: List<Node>) : Access
}

/** One role of the compiled policy. */
data class RolePolicy(val name: String, val extends: List<String>, val grants: Map<String, Grant>)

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

/**
 * Every permission of the application. The generated ones are hashed (the build hashes the same keys); [builtin] ones come from
 * the runtime itself (the scheduled-operation mutations) and are only known to the role check.
 */
class PermissionCatalog(generated: Collection<Permission>, builtin: Collection<Permission> = emptyList()) {
    private val generatedKeys: Set<String> = generated.map { it.key }.toSet()
    val permissions: List<Permission> = (generated + builtin).distinctBy { it.key }.sortedBy { it.key }
    val keys: Set<String> = this.permissions.map { it.key }.toSet()
    val hash: String get() = hash(generatedKeys)

    /** The permissions of one GraphQL type. */
    fun of(type: String): List<EntityPermission<*>> = permissions.filterIsInstance<EntityPermission<*>>().filter { it.type == type }

    fun global(): List<GlobalPermission> = permissions.filterIsInstance<GlobalPermission>()

    companion object {
        /** SHA-256 of the sorted keys, one per line. */
        fun hash(keys: Collection<String>): String =
            MessageDigest.getInstance("SHA-256").digest(keys.sorted().joinToString("\n").toByteArray()).joinToString("") { "%02x".format(it) }

        /** Whether a permission accepts a condition; the others are granted with `true` only (design, section 3). */
        fun isConditional(key: String): Boolean {
            if (key.startsWith("global.")) return false
            val operation = key.substringAfter('.')
            return !(operation == "list" || operation.startsWith("relations.") || operation.startsWith("queries.") || operation.startsWith("subscriptions."))
        }

        /** The GraphQL enum value of a permission of a type: `fields.staffReason.read` is `FIELDS_STAFF_REASON_READ`. */
        fun enumValue(operation: String): String =
            operation.replace('.', '_').replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").uppercase()
    }
}
