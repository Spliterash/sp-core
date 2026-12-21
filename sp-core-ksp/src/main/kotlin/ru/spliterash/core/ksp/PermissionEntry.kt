package ru.spliterash.core.ksp

/**
 * One permission of the catalog. [path] is the chain of Kotlin names of its generated constant below `<Type>Permissions`
 * (`Fields`, `Mail`, `Read`); it is empty for a global permission. [conditional] tells whether a role may attach a condition.
 */
data class PermissionEntry(val key: String, val type: String?, val operation: String, val conditional: Boolean, val path: List<String>)
