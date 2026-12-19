package ru.spliterash.core.persistedqueries

import graphql.language.OperationDefinition
import graphql.parser.Parser
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.concurrency.Upserts
import ru.spliterash.core.security.policy.AccessPolicy

/** The text of a manifest entry. */
class PersistedQueryItem(val hash: String, val query: String)

/** The operations behind `uploadPersistedQueries` and `reloadPersistedQueries`. Both need the transaction of the mutation. */
class PersistedQueries(
    private val store: PersistedQueryStore,
    private val policy: AccessPolicy,
    private val upserts: Upserts,
) {
    /** Adds the pairs to the `DB` storage; a pair that is there already is left as it is. Returns the number of new rows. */
    fun upload(items: List<PersistedQueryItem>): Int {
        policy.check(PersistedQueryPermissions.Upload)
        val db = store as? DatabasePersistedQueryStore ?: throw ValidationFailedException(listOf(Violation(listOf("queries"), "storage", "the persisted queries are read from a folder, not from the database")))
        val violations = ArrayList<Violation>()
        items.forEachIndexed { i, item ->
            if (sha256(item.query) != item.hash.lowercase()) violations += Violation(listOf("queries", i.toString(), "hash"), "hash", "the hash is not the SHA-256 of the query")
            else {
                val problem = try {
                    Parser().parseDocument(item.query).definitions.none { it is OperationDefinition }.let { if (it) "the document has no operation" else null }
                } catch (e: Exception) {
                    e.message ?: "cannot parse the document"
                }
                if (problem != null) violations += Violation(listOf("queries", i.toString(), "query"), "document", problem)
            }
        }
        if (violations.isNotEmpty()) throw ValidationFailedException(violations)
        var added = 0
        for (item in items.distinctBy { it.hash.lowercase() }) {
            val row = PersistedQuery().also { it.hash = item.hash.lowercase(); it.query = item.query }
            if (upserts.insertIfAbsent(row, "hash")) added++
        }
        db.written(items.map { it.hash.lowercase() })
        return added
    }

    /** Reads the folder again; returns the number of texts. */
    fun reload(): Int {
        policy.check(PersistedQueryPermissions.Reload)
        val folder = store as? FolderPersistedQueryStore ?: throw ValidationFailedException(listOf(Violation(emptyList(), "storage", "the persisted queries are in the database, there is no folder to read")))
        return folder.reload()
    }
}
