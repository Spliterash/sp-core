package ru.spliterash.core.ksp

/** An entity that templates generate; [link] is its `TemplateLink` property. */
data class TemplatedModel(val link: String, val templates: List<String>)
