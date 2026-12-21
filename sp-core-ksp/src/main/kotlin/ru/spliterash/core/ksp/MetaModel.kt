package ru.spliterash.core.ksp

/** An entity that is a meta property of [holder]; [field] is the name of the field the holder gets. */
data class MetaModel(val holder: String, val holderFqn: String, val field: String, val mutations: Boolean, val restricted: Boolean)
