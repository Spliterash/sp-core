package ru.spliterash.core.persistedqueries

import graphql.ExecutionInput
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.execution.preparsed.PreparsedDocumentProvider
import graphql.execution.preparsed.persisted.PersistedQuerySupport
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.concurrent.CompletableFuture
import java.util.function.Function

/**
 * The Apollo protocol: `extensions.persistedQuery { version: 1, sha256Hash }`. A hash without a text runs the stored text. A
 * hash with a text is accepted only when the SHA-256 of the text is the hash (the check graphql-java's Apollo support skips for
 * a client that sends both); in the lenient mode the pair is remembered in memory, never written to the store. In the strict
 * mode only the texts of the store run, unless the caller holds the unconditional global permission `customQuery`.
 */
class SpCorePersistedQuerySupport(
    private val store: PersistedQueryStore,
    private val policy: AccessPolicy,
    private val strict: Boolean,
    private val cacheSize: Int,
) : PreparsedDocumentProvider {
    private val learned = LruMap(cacheSize)

    override fun getDocumentAsync(input: ExecutionInput, parseAndValidate: Function<ExecutionInput, PreparsedDocumentEntry>): CompletableFuture<PreparsedDocumentEntry> =
        CompletableFuture.completedFuture(resolve(input, parseAndValidate))

    private fun resolve(input: ExecutionInput, parseAndValidate: Function<ExecutionInput, PreparsedDocumentEntry>): PreparsedDocumentEntry {
        @Suppress("UNCHECKED_CAST")
        val extension = input.extensions["persistedQuery"] as? Map<String, Any?>
        // graphql-java puts its marker in the place of a missing text
        val text = input.query.orEmpty().let { if (it == PersistedQuerySupport.PERSISTED_QUERY_MARKER) "" else it }
        val hash = (extension?.get("sha256Hash") as? String)?.lowercase()
        if (extension == null || hash == null) {
            return if (strict && !allowed(text)) reject(PersistedQueryError.ONLY_PERSISTED_QUERY_ALLOWED, "Only persisted queries are allowed") else parseAndValidate.apply(input)
        }
        if (text.isBlank()) {
            val stored = lookup(hash) ?: return reject(PersistedQueryError.PERSISTED_QUERY_NOT_FOUND, "PersistedQueryNotFound")
            return parseAndValidate.apply(input.transform { it.query(stored) })
        }
        if (sha256(text) != hash) return reject(PersistedQueryError.PERSISTED_QUERY_HASH_MISMATCH, "The hash of the persisted query does not match its text")
        if (store.find(hash) == text) return parseAndValidate.apply(input)
        if (strict && !custom()) return reject(PersistedQueryError.ONLY_PERSISTED_QUERY_ALLOWED, "Only persisted queries are allowed")
        if (!strict) synchronized(learned) { learned[hash] = text }
        return parseAndValidate.apply(input)
    }

    private fun lookup(hash: String): String? {
        val stored = store.find(hash)
        if (stored != null || strict) return stored
        return synchronized(learned) { learned[hash] }
    }

    private fun allowed(text: String) = text.isNotBlank() && (store.find(sha256(text)) == text || custom())

    private fun custom() = policy.isUnconditional(PersistedQueryPermissions.CustomQuery)

    private fun reject(kind: PersistedQueryError, message: String) = PreparsedDocumentEntry(Rejected(kind, message))
}
