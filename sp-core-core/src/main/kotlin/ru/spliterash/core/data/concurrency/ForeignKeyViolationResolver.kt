package ru.spliterash.core.data.concurrency

import ru.spliterash.core.annotations.HasReferencesException
import ru.spliterash.core.data.read.ReadTransactions
import java.sql.SQLException
import java.util.UUID

/**
 * A delete that violates a foreign key (SQLState 23503) becomes [HasReferencesException] with the referencing records.
 * It runs after the rollback, in a new read-only transaction on the primary.
 */
class ForeignKeyViolationResolver(private val reads: ReadTransactions, private val finder: ReferenceFinder) : ConstraintViolationResolver {
    override fun resolve(error: Throwable): Throwable? {
        val violation = generateSequence(error) { it.cause?.takeIf { c -> c !== it } }.filterIsInstance<SQLException>()
            .firstOrNull { it.sqlState == FOREIGN_KEY_VIOLATION } ?: return null
        // The driver's message carries the server's "Detail:" line.
        val match = DELETE_DETAIL.find(violation.message ?: return null) ?: return null
        val id = runCatching { UUID.fromString(match.groupValues[1]) }.getOrNull() ?: return null
        return reads.forcePrimary {
            val type = finder.referencedType(match.groupValues[2], id) ?: return@forcePrimary null
            val references = finder.referencesTo(type, id)
            if (references.isEmpty()) ReferencesVanishedException(error) else HasReferencesException(type.simpleName, id, references)
        }
    }

    private companion object {
        const val FOREIGN_KEY_VIOLATION = "23503"
        val DELETE_DETAIL = Regex("""Key \(\w+\)=\(([^)]+)\) is still referenced from table "([^"]+)"""")
    }
}
