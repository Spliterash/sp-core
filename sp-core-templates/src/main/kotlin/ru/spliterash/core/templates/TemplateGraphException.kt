package ru.spliterash.core.templates

/** A build error of the desired graph: a bug of the template, not of the caller. */
class TemplateGraphException(val template: String, message: String) : RuntimeException("Template $template: $message", null, true, false)
