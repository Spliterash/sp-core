package ru.spliterash.core.templates

import graphql.schema.DataFetchingEnvironment
import jakarta.persistence.EntityManager
import ru.spliterash.core.annotations.NotFoundException
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.graphql.ApiErrorValue
import ru.spliterash.core.graphql.MutationSupport
import ru.spliterash.core.graphql.Perms
import ru.spliterash.core.graphql.RuntimeMutation
import java.util.UUID

/** `restoreTemplateKeys(input: { instanceId, expectedVersion, keys })`: the keys are planned again. */
class RestoreTemplateKeysMutation(private val entityManager: EntityManager, private val store: TemplateStore, private val support: MutationSupport) : RuntimeMutation {
    override val field = "restoreTemplateKeys"
    override val errors = listOf("NotFound", "ValidationFailed", "VersionConflict")

    override fun invoke(env: DataFetchingEnvironment): Any {
        val input = env.getArgument<Map<String, Any?>>("input")!!
        val id = UUID.fromString(input["instanceId"] as String)
        val instance = entityManager.find(TemplateInstance::class.java, id) ?: throw NotFoundException("TemplateInstance", id)
        val permission = Perms.of<Any>(store.registry[instance.template].instanceName, "update")
        support.requireGrant(permission)
        support.check(permission, instance)
        support.checkVersion(instance.javaClass.simpleName, id, instance.version, input["expectedVersion"] as Int?)
        @Suppress("UNCHECKED_CAST")
        val keys = input["keys"] as List<String>
        val unknown = keys.withIndex().filter { it.value !in instance.excludedKeys }
        if (unknown.isNotEmpty()) throw ValidationFailedException(unknown.map { Violation(listOf("keys", it.index.toString()), "TEMPLATE_KEY_NOT_EXCLUDED", "${it.value} is not excluded") })
        instance.excludedKeys = instance.excludedKeys - keys.toSet()
        store.invalidate(id)
        entityManager.flush()
        return ApiErrorValue("TemplateKeysRestored", mapOf("instance" to instance))
    }
}
