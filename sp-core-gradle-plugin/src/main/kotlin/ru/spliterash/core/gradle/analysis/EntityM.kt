package ru.spliterash.core.gradle.analysis

internal class EntityM(
    val name: String,
    val className: String,
    val plural: String,
    val table: String,
    val mutations: List<String>,
    val bulk: Boolean,
    val searchable: List<String>,
    val referenced: Boolean,
    val fields: List<FieldM>,
    val constraints: List<ConstraintM>,
    val audited: Boolean = false,
    val meta: MetaM? = null,
    val template: TemplateEM? = null,
    val templated: TemplatedM? = null,
    val extras: List<ExtraM> = emptyList(),
    val subscribe: Boolean = false,
    val principal: Boolean = false,
)
