package ru.spliterash.core.graphql

import ru.spliterash.core.security.policy.EntityAccessor
import java.util.UUID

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
