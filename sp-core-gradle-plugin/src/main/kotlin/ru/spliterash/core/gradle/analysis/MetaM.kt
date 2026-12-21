package ru.spliterash.core.gradle.analysis

/** A meta property of the holder entity: [field] is the field the holder gets. */
internal class MetaM(val holder: String, val field: String, val mutations: Boolean, val restricted: Boolean)
