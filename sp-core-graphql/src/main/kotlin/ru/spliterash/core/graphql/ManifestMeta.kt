package ru.spliterash.core.graphql

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/** The entity is a meta property of [holder]; the holder's field is [field]. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestMeta(val holder: String = "", val field: String = "", val mutations: Boolean = false, val restricted: Boolean = false)
