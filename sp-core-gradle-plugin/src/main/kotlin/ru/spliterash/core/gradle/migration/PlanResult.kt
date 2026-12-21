package ru.spliterash.core.gradle.migration

/** Result of one `pg-schema-diff plan`: the SQL on stdout (empty when the schemas are equal) or the failure text. */
internal data class PlanResult(val sql: String, val exitCode: Int, val error: String)
