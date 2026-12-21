package ru.spliterash.core.graphql.api

import java.util.UUID

/** An element of a bulk operation. */
data class BulkItemRef(val id: UUID, val expectedVersion: Int? = null)
