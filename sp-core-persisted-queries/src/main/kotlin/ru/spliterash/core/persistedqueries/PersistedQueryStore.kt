package ru.spliterash.core.persistedqueries

/** The persisted texts by hash. */
interface PersistedQueryStore {
    /** The text, or null. */
    fun find(hash: String): String?
}
