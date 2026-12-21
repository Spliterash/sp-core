package ru.spliterash.core.templates

/** One field of the link of an entity with its template, as the API shows it. */
class TemplateFieldState(val field: String, val value: String?, val overridden: Boolean, val reversible: Boolean)
