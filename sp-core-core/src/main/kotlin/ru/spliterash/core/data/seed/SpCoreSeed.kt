package ru.spliterash.core.data.seed

/**
 * Rows an application must have after startup (default settings and the like). The module that owns the rows implements it
 * as a Spring bean: it runs once at startup, and the test kit runs every bean again after it empties the tables.
 * [seed] must be idempotent.
 */
public fun interface SpCoreSeed {
    /** Inserts the rows that are missing; leaves the existing ones alone. */
    public fun seed()
}
