package ru.spliterash.core.ksp

/** [kind] is INSTANCE or SETTINGS: the entity is generated for the template [name]. */
data class TemplateEntityModel(val kind: String, val name: String)
