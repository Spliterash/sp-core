package ru.spliterash.core.gradle.migration

/** An `EXCLUDE` constraint: [table] is `schema.table`, [definition] comes from `pg_get_constraintdef`. */
internal data class ExclusionConstraint(val table: String, val name: String, val definition: String)
