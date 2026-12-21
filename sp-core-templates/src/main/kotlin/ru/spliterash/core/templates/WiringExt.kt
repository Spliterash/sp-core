package ru.spliterash.core.templates

import ru.spliterash.core.graphql.ApiErrorValue

internal val applyErrors = listOf("NotFound", "ValidationFailed", "VersionConflict", "HasReferences")

internal fun applied(r: TemplateApplied) = ApiErrorValue("TemplateApplied", mapOf("created" to r.created, "updated" to r.updated, "deleted" to r.deleted, "skipped" to r.skipped, "instance" to r.instance))
