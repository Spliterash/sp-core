package ru.spliterash.core.persistedqueries

import graphql.ErrorClassification
import graphql.ExecutionInput
import graphql.GraphQLError
import graphql.language.SourceLocation
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.execution.preparsed.PreparsedDocumentProvider
import graphql.execution.preparsed.persisted.PersistedQuerySupport
import ru.spliterash.core.annotations.GlobalPermission
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.concurrent.CompletableFuture
import java.util.function.Function

/** The classifications of the errors of a rejected persisted query. */
enum class PersistedQueryError : ErrorClassification {
    PERSISTED_QUERY_NOT_FOUND,
    PERSISTED_QUERY_HASH_MISMATCH,
    ONLY_PERSISTED_QUERY_ALLOWED,
}

/** The three global permissions of the module. */
object PersistedQueryPermissions {
    val CustomQuery = GlobalPermission("customQuery")
    val Upload = GlobalPermission("uploadPersistedQueries")
    val Reload = GlobalPermission("reloadPersistedQueries")
}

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

/** The error of a rejected query; written by hand because graphql-java's self-typed error builder overflows the Kotlin compiler. */
private class Rejected(private val kind: PersistedQueryError, private val text: String) : GraphQLError {
    override fun getMessage(): String = text
    override fun getLocations(): List<SourceLocation>? = null
    override fun getErrorType(): ErrorClassification = kind
}
