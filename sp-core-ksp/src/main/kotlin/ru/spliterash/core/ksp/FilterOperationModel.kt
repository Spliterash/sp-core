package ru.spliterash.core.ksp

/** A custom filter operation: [filters] are the names of the `FilterKind`s whose input gets `name: valueType`. */
data class FilterOperationModel(val fqn: String, val name: String, val filters: List<String>, val valueType: String)
