package ru.spliterash.core.annotations

import java.util.UUID

/**
 * The record does not exist.
 *
 * @property type entity type, e.g. `Product`
 * @property id the requested id
 */
public class NotFoundException(public val type: String, public val id: UUID) : CommonErrorException("$type $id was not found")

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
 * References of one type through one field.
 *
 * @property type entity type that holds the references
 * @property field the property of that type
 * @property count how many records reference the target
 * @property ids some of them, or null when the caller may not read that type unconditionally
 */
public data class ReferenceGroup(val type: String, val field: String, val count: Int, val ids: List<UUID>? = null)

/**
 * The record cannot be deleted because other records still point to it.
 *
 * @property type entity type of the record that was to be deleted
 * @property id id of that record
 * @property references the records that point to it (the first few)
 * @property groups the references counted per type and field
 */
public class HasReferencesException(
    public val type: String,
    public val id: UUID,
    public val references: List<BlockingReference>,
    public val groups: List<ReferenceGroup> = references.groupBy { it.type to it.attribute }
        .map { (key, refs) -> ReferenceGroup(key.first, key.second, refs.size, refs.map { it.id }) },
) : CommonErrorException("$type $id is referenced by " + groups.joinToString { "${it.type}.${it.field} (${it.count})" })

/**
 * One violated rule.
 *
 * @property path the input field, one element per level (list indexes included)
 * @property code stable machine-readable rule code, e.g. `notNull` or `unique`
 * @property message what is wrong with it
 */
public data class Violation(val path: List<String>, val code: String, val message: String) {
    /** A violation of a top-level field with the code `invalid`. */
    public constructor(path: String, message: String) : this(listOf(path), "invalid", message)

    /** The path as one dotted string, for messages. */
    public val dotted: String get() = path.joinToString(".")
}

/**
 * The input is not acceptable.
 *
 * @property violations every broken rule
 */
public class ValidationFailedException(
    public val violations: List<Violation>,
) : CommonErrorException("Validation failed: " + violations.joinToString { "${it.dotted}: ${it.message}" })

/**
 * A state machine refused the event.
 *
 * @property event the event
 * @property from the state the entity was in
 * @property failedGuards names of the guards that said no
 */
public class IllegalTransitionException(
    public val event: String,
    public val from: String,
    public val failedGuards: List<String> = emptyList(),
) : CommonErrorException("Event $event is not allowed in state $from")

/**
 * One element of a bulk operation that failed.
 *
 * @property id the element
 * @property error why
 */
public data class BulkItemFailure(val id: UUID, val error: ApiException)

/**
 * A bulk operation was not applied to any element; [items] explains the elements that failed.
 *
 * @property items the failed elements
 */
public class BulkFailedException(public val items: List<BulkItemFailure>) :
    CommonErrorException("Bulk operation failed for ${items.size} item(s)")
