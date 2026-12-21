package ru.spliterash.core.annotations

import java.security.MessageDigest

/**
 * The one rule of the names of constraints and indexes that nobody names: the Hibernate naming strategy of the application and
 * the KSP processor (the constraint catalog) call the same functions, so the name in the database and in the catalog never differ.
 *
 * A name is `<prefix>_<table>_<column>_<column>…` in snake case; a name over the 63 bytes of PostgreSQL is cut to 54 characters,
 * an underscore and the first 8 hex digits of the SHA-256 of the whole name.
 */
public object ConstraintNames {
    private const val LIMIT = 63

    /** `createdAt` → `created_at`: the same conversion as the physical naming strategy of sp-core. */
    public fun snake(raw: String): String = raw.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()

    /** The name of the foreign key of [columns] of [table]: `fk_<table>_<columns>`. */
    public fun foreignKey(table: String, columns: List<String>): String = named("fk", table, columns)

    /** The name of the unique constraint of [columns] of [table]: `uq_<table>_<columns>`. */
    public fun uniqueKey(table: String, columns: List<String>): String = named("uq", table, columns)

    /** The name of the index of [columns] of [table]: `idx_<table>_<columns>`. */
    public fun index(table: String, columns: List<String>): String = named("idx", table, columns)

    /**
     * The name PostgreSQL gives to a unique constraint that Hibernate 7 leaves unnamed (`@Column(unique = true)`, `@JoinColumn(unique = true)`,
     * an unnamed `@UniqueConstraint` or unique `@Index`): `<table>_<columns>_key`, the longer of table and columns shortened until 63 bytes fit.
     */
    public fun inlineUnique(table: String, columns: List<String>): String {
        val tableName = snake(table)
        val columnNames = columns.joinToString("_") { snake(it) }.take(LIMIT)
        var t = tableName.length
        var c = columnNames.length
        val available = LIMIT - "_key".length - 1
        while (t + c > available) if (t > c) t-- else c--
        return tableName.take(t) + "_" + columnNames.take(c) + "_key"
    }

    /** Keeps a name within the 63 bytes of a PostgreSQL identifier; the cut part is replaced by a hash, so two long names never collide. */
    public fun truncate(name: String): String =
        if (name.length <= LIMIT) name else name.take(54) + "_" + sha256Hex(name).take(8)

    private fun named(prefix: String, table: String, columns: List<String>): String =
        truncate("${prefix}_${snake(table)}_${columns.joinToString("_") { snake(it) }}")

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
