package ru.spliterash.core.graphql

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/** A place that refers to an entity: a foreign key (`kind` FK) or an id inside a JSON column (`kind` JSON, with the SQL/JSON path). */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestReference(
    val owner: String = "",
    val field: String = "",
    val target: String = "",
    val kind: String = "",
    val jsonPath: String? = null,
    val acyclic: Boolean = false,
)
