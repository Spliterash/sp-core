package ru.spliterash.core.gradle.analysis

internal class ConnM(
    val parent: String,
    val name: String,
    val child: String,
    val field: String?,
    val function: String?,
    val restricted: Boolean = false,
)
