package ru.spliterash.core.graphql

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestOperation(val kind: String = "", val field: String? = null, val entry: String = "", val errors: List<String> = emptyList(), val wrapper: String? = null)
