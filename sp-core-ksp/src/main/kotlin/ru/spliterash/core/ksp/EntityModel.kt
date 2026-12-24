package ru.spliterash.core.ksp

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
    val createHooks: String? = null,
    val updateHooks: String? = null,
    val deleteHooks: String? = null,
    val extras: List<ExtraModel> = emptyList(),
    /** Whether the module knows an entity that points to this one (foreign key or JSON reference). */
    val referenced: Boolean,
    /** Marked `@Audited` (Envers): the entity has a history and so the `history` permission. */
    val audited: Boolean = false,
    val meta: MetaModel? = null,
    val template: TemplateEntityModel? = null,
    val templated: TemplatedModel? = null,
    val subscribe: Boolean = false,
    val principal: Boolean = false,
)
