package ru.spliterash.core.ksp

/** A class stored in a JSON column: a data class ([subtypes] empty) or the root of a sealed hierarchy. */
data class JsonModel(val fqn: String, val name: String, val fields: List<FieldModel>, val poly: Boolean, val subtypes: List<SubtypeModel>, val parent: String?)
