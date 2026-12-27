package ru.spliterash.core.gradle.analysis

internal class FieldM(
    val name: String,
    val type: TypeR,
    val input: Boolean,
    val required: Boolean,
    val connection: String?,
    val refTarget: String?,
    val acyclic: Boolean,
    val fk: String?,
    val restrictedRead: Boolean,
    val restrictedWrite: Boolean = restrictedRead && input,
    val filterable: Boolean = false,
    val refField: String? = null,
)
