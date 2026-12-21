package ru.spliterash.core.graphql

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/** A constraint of the database an entity declares: `kind` is UNIQUE, FK, DB (static SQL: partial unique, exclusion) or CHECK. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestConstraint(
    val name: String = "",
    val table: String = "",
    val kind: String = "",
    val entity: String = "",
    val fields: List<String> = emptyList(),
    val target: String? = null,
)
