package ru.spliterash.core.gradle.roles

/** What the build knows about the permission catalog: keys, and whether a condition is allowed on each. */
internal class CatalogModel(val conditional: Map<String, Boolean>, val hash: String) {
    val keys get() = conditional.keys
}
