package ru.spliterash.core.graphql.api

/** What \`bulkUpdateX\` returns on success: the changed records. */
class BulkResult(val type: String, val items: List<Any>)
