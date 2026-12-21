package ru.spliterash.core.ksp

data class ErrorModel(val fqn: String, val type: String, val category: String, val fields: List<FieldModel>)
