package ru.spliterash.core.templates

/** A field of the plan: the values are JSON text. [overridden] fields are not written unless the caller asks. */
class FieldChange(val field: String, val from: String, val to: String, val overridden: Boolean)
