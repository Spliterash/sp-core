package ru.spliterash.core.graphql

import org.slf4j.LoggerFactory
import ru.spliterash.core.annotations.ApiException
import ru.spliterash.core.annotations.BulkFailedException
import ru.spliterash.core.annotations.HasReferencesException
import ru.spliterash.core.annotations.IllegalTransitionException
import ru.spliterash.core.annotations.NotFoundException
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.VersionConflictException
import ru.spliterash.core.data.read.ReadTransactions
import ru.spliterash.core.annotations.ErrorFields
import jakarta.persistence.EntityManager

/** Turns the exceptions of the API into the values of the error types of the schema. */
class ApiErrorMapper(
    private val registry: () -> ApiRegistry,
    private val reads: ReadTransactions,
    private val entityManager: EntityManager,
    serializers: List<ErrorFields<*>>,
) {
    private val log = LoggerFactory.getLogger(ApiErrorMapper::class.java)
    private val custom: Map<Class<*>, ErrorFields<*>> = serializers.associateBy { it.errorClass }

    fun map(error: ApiException): ApiErrorValue {
        val type = registry().errorTypeOf(error)
        val fields = LinkedHashMap<String, Any?>()
        fields["code"] = error.code
        fields["message"] = error.message ?: type
        when (error) {
            is NotFoundException -> { fields["type"] = typeName(error.type); fields["id"] = error.id }
            is VersionConflictException -> {
                fields["currentVersion"] = error.currentVersion
                fields["current"] = current(error)
            }
            is ValidationFailedException -> fields["violations"] = error.violations
            is IllegalTransitionException -> { fields["event"] = error.event; fields["from"] = error.from; fields["failedGuards"] = error.failedGuards }
            is HasReferencesException -> fields["references"] = error.groups.map { it.copy(type = typeName(it.type)) }
            is BulkFailedException -> fields["items"] = error.items.map { mapOf("id" to it.id, "error" to map(it.error)) }
            else -> @Suppress("UNCHECKED_CAST") (custom[error.javaClass] as? ErrorFields<ApiException>)?.let { fields += it.fields(error) }
                ?: log.warn("No ErrorFields for ${error.javaClass.name}: its fields are not in the response")
        }
        return ApiErrorValue(type, fields)
    }

    /** The API name of an entity given by its API name or by the simple name of its class. */
    private fun typeName(type: String): String = registry().let { r -> r.entities[type]?.name ?: r.entities.values.firstOrNull { it.entityClass.simpleName == type }?.name } ?: type

    private fun current(error: VersionConflictException): Any? {
        if (error.type == "ScheduledOperation") return reads.forcePrimary { entityManager.find(ru.spliterash.core.graphql.scheduled.ScheduledOperation::class.java, error.id) }
        val descriptor = registry().let { r -> r.entities[error.type] ?: r.entities.values.firstOrNull { it.entityClass.simpleName == error.type } } ?: return null
        return reads.forcePrimary { entityManager.find(descriptor.entityClass, error.id) }
    }
}
