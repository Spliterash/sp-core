package ru.spliterash.core.annotations

import java.util.UUID

/**
 * References of one type through one field.
 *
 * @property type entity type that holds the references
 * @property field the property of that type
 * @property count how many records reference the target
 * @property ids the first of them (`whereUsed` pages through the rest), or null when the caller may not read that type unconditionally
 */
public data class ReferenceGroup(val type: String, val field: String, val count: Int, val ids: List<UUID>? = null)
