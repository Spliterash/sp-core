package ru.spliterash.core.graphql

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestEntity(
    val name: String = "",
    val className: String = "",
    val plural: String = "",
    val table: String = "",
    val mutations: List<String> = emptyList(),
    val bulk: Boolean = false,
    val searchable: List<String> = emptyList(),
    val audited: Boolean = false,
    val subscribe: Boolean = false,
    val meta: ManifestMeta? = null,
)
