package ru.spliterash.core.ksp

/** One virtual field declared on an `@ApiExtra` data class. */
data class ExtraFieldModel(
    val name: String,
    val type: TypeRef,
    val hasDefault: Boolean,
    val refTarget: String? = null,
    val restrictedWrite: Boolean = false,
) {
    /** Required in GraphQL when non-null and without a Kotlin default value. */
    val required: Boolean get() = !hasDefault && !type.nullable
}
