package ru.spliterash.core.ksp

data class ReferenceModel(val owner: String, val field: String, val target: String, val kind: String, val jsonPath: String?, val acyclic: Boolean, val fkName: String?)
