package ru.spliterash.core.graphql

import org.slf4j.LoggerFactory
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.concurrency.ConstraintViolationResolver
import java.sql.SQLException

/**
 * A violated constraint of the database becomes a `ValidationFailed` with a violation on every input field the constraint covers.
 * The catalog of constraints comes from the manifest. A constraint that is not in it is logged and stays an ordinary failure.
 * It runs after the rollback, so it does not read the database.
 */
class ApiConstraintResolver(private val manifest: () -> Manifest) : ConstraintViolationResolver {
    private val log = LoggerFactory.getLogger(ApiConstraintResolver::class.java)

    override fun resolve(error: Throwable): Throwable? {
        val sql = generateSequence(error) { it.cause?.takeIf { c -> c !== it } }.filterIsInstance<SQLException>().firstOrNull { it.sqlState != null } ?: return null
        val message = sql.message ?: return null
        val name = CONSTRAINT.find(message)?.groupValues?.get(1) ?: return null
        val kind = when (sql.sqlState) {
            UNIQUE -> "unique" to "already exists"
            FOREIGN_KEY -> if ("is not present in table" in message) "reference.notFound" to "does not exist" else return null
            CHECK -> "check.$name" to "violates the constraint $name"
            EXCLUSION -> "exclusion" to "conflicts with another record"
            else -> return null
        }
        val constraint = manifest().constraints.firstOrNull { it.name == name }
        if (constraint == null) {
            log.error("The constraint $name (SQLSTATE ${sql.sqlState}) is not in the constraint catalog: declare it with @UniqueConstraint, a named foreign key or @DbConstraint")
            return null
        }
        val entity = manifest().entity(constraint.entity)
        val paths = constraint.fields.map { field -> if (constraint.kind == "FK" || isReference(entity, field)) field + "Id" else field }
        return ValidationFailedException(paths.map { Violation(listOf(it), kind.first, "$it ${kind.second}") })
    }

    private fun isReference(entity: ManifestEntity?, field: String) = manifest().references.any { it.owner == entity?.name && it.field == field && it.kind == "FK" }

    private companion object {
        const val UNIQUE = "23505"
        const val FOREIGN_KEY = "23503"
        const val CHECK = "23514"
        const val EXCLUSION = "23P01"
        val CONSTRAINT = Regex("constraint \"([^\"]+)\"")
    }
}
