package ru.spliterash.core.graphql

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestConnection(
    val parent: String = "",
    val name: String = "",
    val child: String = "",
    val field: String? = null,
    val custom: Boolean = false,
    val restricted: Boolean = false,
)
