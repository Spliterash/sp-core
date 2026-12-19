package ru.spliterash.core.graphql

import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.security.policy.EntityAccessor
import java.util.UUID

/**
 * The permissions of the generic runtime, which knows entities by name only. Every key made here exists in the catalog the
 * code generator derived from the same model; application code uses the generated constants instead.
 */
object Perms {
    @Suppress("UNCHECKED_CAST")
    fun <E : Any> of(type: String, operation: String): EntityPermission<E> = EntityPermission(type, operation)

    fun read(type: String): EntityPermission<Any> = of(type, "read")
    fun list(type: String): EntityPermission<Any> = of(type, "list")
    fun history(type: String): EntityPermission<Any> = of(type, "history")
    fun relation(parent: String, name: String): EntityPermission<Any> = of(parent, "relations.$name")
    fun fieldRead(type: String, field: String): EntityPermission<Any> = of(type, "fields.$field.read")
}

/** Reads entity properties through the generated descriptors, so the policy needs no reflection. */
class RegistryAccessor(private val registry: () -> ApiRegistry) : EntityAccessor {
    @Suppress("UNCHECKED_CAST")
    override fun read(type: String, entity: Any, field: String): Any? = try {
        (registry().entity(type).field(field) as ru.spliterash.core.graphql.api.ApiField<Any>).read(entity)
    } catch (e: UninitializedPropertyAccessException) {
        null
    }

    override fun idOf(entity: Any): UUID? = ru.spliterash.core.graphql.api.ProxyIds.idOf(entity)
}
