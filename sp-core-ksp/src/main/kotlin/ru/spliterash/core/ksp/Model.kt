package ru.spliterash.core.ksp

/** What a property type looks like in the API. */
enum class Kind { STRING, INT, LONG, DOUBLE, BOOLEAN, ID, INSTANT, DURATION, ENUM, ENTITY, OBJECT, POLY }

/**
 * A type in the API. [name] is the GraphQL scalar or type name, [fqn] the Kotlin class (for ENUM, ENTITY, OBJECT, POLY) and
 * [list] tells that the property is a list of it.
 */
data class TypeRef(val kind: Kind, val name: String, val fqn: String, val list: Boolean, val nullable: Boolean) {
    /** The Kotlin type of one element (nullable when the property is a non-list nullable). */
    val kotlinElement: String
        get() = when (kind) {
            Kind.STRING -> "kotlin.String"
            Kind.INT -> "kotlin.Int"
            Kind.LONG -> "kotlin.Long"
            Kind.DOUBLE -> "kotlin.Double"
            Kind.BOOLEAN -> "kotlin.Boolean"
            Kind.ID -> "java.util.UUID"
            Kind.INSTANT -> "java.time.Instant"
            Kind.DURATION -> "java.time.Duration"
            else -> fqn
        }

    /** The Kotlin type of the property. */
    val kotlin: String get() = (if (list) "kotlin.collections.List<$kotlinElement>" else kotlinElement) + if (nullable) "?" else ""
}

/** A property of an entity, a JSON class or an error. */
data class FieldModel(
    val name: String,
    val type: TypeRef,
    val input: Boolean = false,
    /** `lateinit` or a constructor parameter without default: the client must send it on create. */
    val required: Boolean = false,
    val connection: String? = null,
    /** GraphQL name of the entity an id in a JSON value refers to. */
    val refTarget: String? = null,
    val acyclic: Boolean = false,
    /** Name of the foreign key constraint of a to-one property. */
    val fkName: String? = null,
    /** Marked @Restricted: a private field the access policy may hide. */
    val restricted: Boolean = false,
)

data class EnumModel(val fqn: String, val name: String, val values: List<String>)

data class SubtypeModel(val fqn: String, val key: String)

/** A class stored in a JSON column: a data class ([subtypes] empty) or the root of a sealed hierarchy. */
data class JsonModel(val fqn: String, val name: String, val fields: List<FieldModel>, val poly: Boolean, val subtypes: List<SubtypeModel>, val parent: String?)

data class ConstraintModel(val name: String, val kind: String, val fields: List<String>)

data class ActionParam(val name: String, val type: TypeRef)

/** [field] is the name of the mutation when it is not `<name><Entity>`. */
data class ActionModel(val owner: String, val ownerFqn: String, val name: String, val function: String, val entity: String?, val params: List<ActionParam>, val result: TypeRef?, val field: String? = null, val transactional: Boolean = true)

/** A template of the module: the declaration the instance and settings entities of the API are made from. */
data class TemplateModel(val name: String, val revision: Int, val fqn: String, val paramsFqn: String, val settingsFqn: String, val generates: List<String>)

/** [kind] is INSTANCE or SETTINGS: the entity is generated for the template [name]. */
data class TemplateEntityModel(val kind: String, val name: String)

/** An entity that templates generate; [link] is its `TemplateLink` property. */
data class TemplatedModel(val link: String, val templates: List<String>)

/** An entity that is a meta property of [holder]; [field] is the name of the field the holder gets. */
data class MetaModel(val holder: String, val holderFqn: String, val field: String, val mutations: Boolean, val restricted: Boolean)

data class EntityModel(
    val fqn: String,
    val name: String,
    val plural: String,
    val table: String,
    val mutations: List<String>,
    val bulk: Boolean,
    val searchable: List<String>,
    val fields: List<FieldModel>,
    val constraints: List<ConstraintModel>,
    val rules: String?,
    val hooks: String?,
    /** Whether the module knows an entity that points to this one (foreign key or JSON reference). */
    val referenced: Boolean,
    /** Marked `@Audited` (Envers): the entity has a history and so the `history` permission. */
    val audited: Boolean = false,
    val meta: MetaModel? = null,
    val template: TemplateEntityModel? = null,
    val templated: TemplatedModel? = null,
)

/** A root query or subscription declared with `@ApiQuery` / `@ApiSubscription`. */
data class NamedRootModel(val entity: String, val name: String)

data class ErrorModel(val fqn: String, val type: String, val category: String, val fields: List<FieldModel>)

data class ConnectionModel(val parent: String, val name: String, val child: String, val field: String?, val function: String?, val ownerFqn: String?)

data class ReferenceModel(val owner: String, val field: String, val target: String, val kind: String, val jsonPath: String?, val acyclic: Boolean, val fkName: String?)

data class ModuleModel(
    val entities: List<EntityModel>,
    val enums: List<EnumModel>,
    val json: List<JsonModel>,
    val errors: List<ErrorModel>,
    val actions: List<ActionModel>,
    val connections: List<ConnectionModel>,
    val references: List<ReferenceModel>,
    val dispatchers: List<DispatcherModel>,
    val filterOperations: List<FilterOperationModel> = emptyList(),
    val queries: List<NamedRootModel> = emptyList(),
    val subscriptions: List<NamedRootModel> = emptyList(),
    val templates: List<TemplateModel> = emptyList(),
)

data class DispatcherModel(val root: String, val handler: String, val subtypes: List<String>)

/** A custom filter operation: [filters] are the names of the `FilterKind`s whose input gets `name: valueType`. */
data class FilterOperationModel(val fqn: String, val name: String, val filters: List<String>, val valueType: String)
