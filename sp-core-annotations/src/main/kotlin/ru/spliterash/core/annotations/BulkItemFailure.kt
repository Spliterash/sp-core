package ru.spliterash.core.annotations

import java.util.UUID

/**
 * One element of a bulk operation that failed.
 *
 * @property id the element
 * @property error why
 */
public data class BulkItemFailure(val id: UUID, val error: ApiException)
