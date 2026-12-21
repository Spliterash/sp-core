package ru.spliterash.core.ksp

data class ConnectionModel(
    val parent: String,
    val name: String,
    val child: String,
    val field: String?,
    val function: String?,
    val ownerFqn: String?,
    val restricted: Boolean = false,
)
