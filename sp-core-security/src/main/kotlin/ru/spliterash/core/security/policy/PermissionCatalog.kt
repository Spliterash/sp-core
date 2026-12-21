package ru.spliterash.core.security.policy

import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.annotations.GlobalPermission
import ru.spliterash.core.annotations.Permission
import java.security.MessageDigest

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

        /** Whether an operation of an entity applies to a specific instance (returned by `availablePermissions`). */
        fun isInstanceLevel(operation: String): Boolean =
            operation == "read" || operation == "update" || operation == "delete" || operation == "history" ||
                operation.startsWith("actions.") || operation.startsWith("fields.")
    }
}
