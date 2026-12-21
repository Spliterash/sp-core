package ru.spliterash.core.ksp

/** Virtual input fields attached to one mutation kind (`CREATE`, `UPDATE`, `DELETE`) of an `@Api` entity via `@ApiExtra`. */
data class ExtraModel(
    val mutation: String,
    val fqn: String,
    val fields: List<ExtraFieldModel>,
)
