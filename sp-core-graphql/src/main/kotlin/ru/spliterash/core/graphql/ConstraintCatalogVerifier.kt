package ru.spliterash.core.graphql

import javax.sql.DataSource

/**
 * Compares the constraint catalog of the manifest with the database: a unique, foreign key, exclusion or check constraint (or a
 * unique index) of an `@Api` table that the catalog does not know can never be reported as a field error, and a catalog entry
 * the database does not have is a stale declaration. [problems] is empty when both sides agree; call it from an integration test.
 *
 * Checks that Hibernate adds for enum columns (`<table>_<column>_check`) do not count: the API validates enums itself.
 */
class ConstraintCatalogVerifier(private val dataSource: DataSource, private val manifest: () -> Manifest) {
    fun problems(): List<String> {
        val catalog = manifest().constraints
        val tables = manifest().entities.map { it.table }.distinct()
        // Constraint names are unique per table only: the embedded template link has the same foreign key name in every templated table.
        val found = HashSet<Pair<String, String>>()
        dataSource.connection.use { connection ->
            connection.prepareStatement(SQL).use { statement ->
                val array = connection.createArrayOf("text", tables.toTypedArray())
                statement.setArray(1, array)
                statement.setArray(2, array)
                statement.executeQuery().use { rs -> while (rs.next()) found += rs.getString("table_name") to rs.getString("name") }
            }
        }
        val problems = ArrayList<String>()
        for ((table, name) in found.sortedWith(compareBy({ it.second }, { it.first }))) {
            if (catalog.none { it.name == name && it.table == table } && !(name.endsWith("_check") && name.startsWith(table + "_"))) {
                problems += "The database constraint $name of $table is not in the constraint catalog; declare it with @UniqueConstraint, a named foreign key or @DbConstraint"
            }
        }
        for (c in catalog.sortedBy { it.name }) {
            if (c.table to c.name !in found) problems += "The catalog constraint ${c.name} of ${c.entity} (table ${c.table}) does not exist in the database"
        }
        return problems
    }

    private companion object {
        const val SQL = """
            select c.conname as name, t.relname as table_name
              from pg_constraint c
              join pg_class t on t.oid = c.conrelid
              join pg_namespace n on n.oid = t.relnamespace
             where n.nspname = current_schema() and t.relname = any (?) and c.contype in ('u', 'f', 'x', 'c')
            union all
            select i.relname, t.relname
              from pg_index x
              join pg_class i on i.oid = x.indexrelid
              join pg_class t on t.oid = x.indrelid
              join pg_namespace n on n.oid = t.relnamespace
             where n.nspname = current_schema() and t.relname = any (?) and x.indisunique and not x.indisprimary
               and not exists (select 1 from pg_constraint k where k.conindid = x.indexrelid)
        """
    }
}
