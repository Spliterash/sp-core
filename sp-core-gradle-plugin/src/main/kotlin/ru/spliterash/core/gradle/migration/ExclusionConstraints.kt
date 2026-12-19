package ru.spliterash.core.gradle.migration

import org.gradle.api.GradleException

/** An `EXCLUDE` constraint: [table] is `schema.table`, [definition] comes from `pg_get_constraintdef`. */
internal data class ExclusionConstraint(val table: String, val name: String, val definition: String)

/**
 * pg-schema-diff has no model for exclusion constraints: it sees only their backing gist index, so a missing constraint
 * becomes a plain `CREATE INDEX` (which is not an exclusion) and a removed one a `DROP INDEX` PostgreSQL refuses.
 * This class reads the real constraints from the catalog and repairs the plan (docs/adr/0001-pg-schema-diff.md).
 */
internal object ExclusionConstraints {
    private const val QUERY = "SELECT n.nspname || '.' || c.relname, con.conname, pg_get_constraintdef(con.oid) " +
        "FROM pg_constraint con JOIN pg_class c ON c.oid = con.conrelid JOIN pg_namespace n ON n.oid = c.relnamespace " +
        "WHERE con.contype = 'x' AND n.nspname IN ('public', 'history') ORDER BY 1, 2"

    fun read(lab: PostgresLab, database: String): List<ExclusionConstraint> =
        lab.query(database, QUERY).map { ExclusionConstraint(it[0], it[1], it[2]) }

    /** Constraints with the same name and table whose definitions differ: no automatic plan exists for them. */
    fun changed(from: List<ExclusionConstraint>, to: List<ExclusionConstraint>): List<String> =
        from.mapNotNull { old ->
            val new = to.firstOrNull { it.table == old.table && it.name == old.name }
            if (new != null && new.definition != old.definition) "${old.table}.${old.name}: ${old.definition} -> ${new.definition}" else null
        }

    /** Replaces the backing-index statements of exclusion constraints in [plan] with real `ADD/DROP CONSTRAINT` statements. */
    fun repair(plan: String, from: List<ExclusionConstraint>, to: List<ExclusionConstraint>): String {
        val changed = changed(from, to)
        if (changed.isNotEmpty()) {
            throw GradleException("sp-core: EXCLUDE constraint definition changed, write this migration by hand:\n" + changed.joinToString("\n"))
        }
        var result = plan
        for (added in to.filter { n -> from.none { it.table == n.table && it.name == n.name } }) {
            val create = Regex("^CREATE (?:UNIQUE )?INDEX \"?" + Regex.escape(added.name) + "\"? ON [^\\n]*;$", RegexOption.MULTILINE)
            result = create.replace(result) { "ALTER TABLE ${quote(added.table)} ADD CONSTRAINT \"${added.name}\" ${added.definition};" }
        }
        for (removed in from.filter { o -> to.none { it.table == o.table && it.name == o.name } }) {
            val drop = Regex("^DROP INDEX (?:CONCURRENTLY )?${quote(removed.table.substringBefore('.'))}\\.\"" + Regex.escape(removed.name) + "\";$", RegexOption.MULTILINE)
            result = drop.replace(result) { "ALTER TABLE ${quote(removed.table)} DROP CONSTRAINT \"${removed.name}\";" }
        }
        return result
    }

    private fun quote(qualified: String) = qualified.split('.').joinToString(".") { "\"$it\"" }
}
