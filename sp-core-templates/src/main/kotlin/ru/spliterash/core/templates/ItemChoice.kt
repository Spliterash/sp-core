package ru.spliterash.core.templates

/** The choice of a caller for one item of the plan. */
class ItemChoice(
    val key: String,
    val skip: Boolean = false,
    val overwriteFields: List<String> = emptyList(),
    val takeover: Boolean = false,
    val resolve: ConflictResolve? = null,
)
