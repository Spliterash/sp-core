package ru.spliterash.core.annotations

import java.util.UUID

/**
 * A reference that blocks an operation.
 *
 * @property type entity type of the record that points to the target
 * @property id id of that record
 * @property attribute the attribute that holds the foreign key
 */
public data class BlockingReference(val type: String, val id: UUID, val attribute: String)
