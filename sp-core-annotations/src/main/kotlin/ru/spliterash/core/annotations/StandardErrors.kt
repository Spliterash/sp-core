package ru.spliterash.core.annotations

import java.util.UUID

/**
 * A record was changed by somebody else: the version the client saw is not the current one.
 *
 * @property type entity type, e.g. `Product`
 * @property id id of the record
 * @property currentVersion version the record has now (the client re-reads and retries)
 */
public class VersionConflictException(
    public val type: String,
    public val id: UUID,
    public val currentVersion: Int,
) : CommonErrorException("$type $id was changed concurrently, current version is $currentVersion")

/**
 * A reference that blocks an operation.
 *
 * @property type entity type of the record that points to the target
 * @property id id of that record
 * @property attribute the attribute that holds the foreign key
 */
public data class BlockingReference(val type: String, val id: UUID, val attribute: String)

/**
 * The record cannot be deleted because other records still point to it.
 *
 * @property type entity type of the record that was to be deleted
 * @property id id of that record
 * @property references the records that point to it (the first few)
 */
public class HasReferencesException(
    public val type: String,
    public val id: UUID,
    public val references: List<BlockingReference>,
) : CommonErrorException("$type $id is referenced by " + references.joinToString { "${it.type} ${it.id}.${it.attribute}" })

/**
 * One violated rule.
 *
 * @property path the input field
 * @property message what is wrong with it
 */
public data class Violation(val path: String, val message: String)

/**
 * The input is not acceptable.
 *
 * @property violations every broken rule
 */
public class ValidationFailedException(
    public val violations: List<Violation>,
) : CommonErrorException("Validation failed: " + violations.joinToString { "${it.path}: ${it.message}" })
