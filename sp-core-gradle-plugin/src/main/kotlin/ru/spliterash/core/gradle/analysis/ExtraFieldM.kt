package ru.spliterash.core.gradle.analysis

internal class ExtraFieldM(
    val name: String,
    val type: TypeR,
    val required: Boolean,
    val refTarget: String?,
    val restrictedWrite: Boolean,
)
