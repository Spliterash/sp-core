package ru.spliterash.core.graphql

import org.hibernate.Hibernate
import ru.spliterash.core.graphql.api.ActionOperation
import ru.spliterash.core.graphql.api.ActionProvider
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.api.CrudOperations
import ru.spliterash.core.graphql.api.CustomConnection
import ru.spliterash.core.graphql.api.CustomConnectionProvider
import ru.spliterash.core.annotations.ErrorFields
import ru.spliterash.core.graphql.api.JsonDescriptor
import ru.spliterash.core.graphql.api.PolyDescriptor
import ru.spliterash.core.annotations.ApiException
import ru.spliterash.core.annotations.ErrorNames

/** Everything the generated code registers, indexed for the runtime. */
class ApiRegistry(
    descriptors: List<ApiDescriptor<*>>,
    jsons: List<JsonDescriptor<*>>,
    polys: List<PolyDescriptor<*>>,
    cruds: List<CrudOperations<*>>,
    actions: List<ActionProvider>,
    customConnections: List<CustomConnectionProvider>,
    errorFields: List<ErrorFields<*>>,
    val manifest: Manifest,
) {
    val entities: Map<String, ApiDescriptor<*>> = descriptors.associateBy { it.name }
    val entityByClass: Map<Class<*>, ApiDescriptor<*>> = descriptors.associateBy { it.entityClass }
    val jsonByClass: Map<Class<*>, JsonDescriptor<*>> = jsons.associateBy { it.type }
    val polyByClass: Map<Class<*>, PolyDescriptor<*>> = polys.associateBy { it.root }
    val crud: Map<String, CrudOperations<*>> = cruds.associateBy { it.descriptor.name }
    val actions: Map<String, ActionOperation> = actions.flatMap { it.operations }.associateBy { it.field }
    val customConnections: List<CustomConnection> = customConnections.flatMap { it.connections }
    val errorFields: Map<Class<*>, ErrorFields<*>> = errorFields.associateBy { it.errorClass }

    fun entity(name: String): ApiDescriptor<*> = entities[name] ?: error("No @Api entity named $name")

    /** The descriptor of an entity instance, also of a Hibernate proxy that is not loaded. */
    fun descriptorOf(entity: Any): ApiDescriptor<*>? = entityByClass[Hibernate.getClassLazy(entity)]

    /** GraphQL type name of a value: an entity, a subtype of a JSON hierarchy or a data class. */
    fun typeNameOf(value: Any): String? {
        val type = Hibernate.getClassLazy(value)
        entityByClass[type]?.let { return it.name }
        jsonByClass[type]?.let { return it.name }
        return polyByClass.values.firstNotNullOfOrNull { poly -> poly.subtypes.entries.firstOrNull { it.key == type }?.value }
    }

    /** GraphQL type name of an error: standard errors and domain errors share the one naming rule. */
    fun errorTypeOf(error: ApiException): String = ErrorNames.typeName(error.javaClass)
}
