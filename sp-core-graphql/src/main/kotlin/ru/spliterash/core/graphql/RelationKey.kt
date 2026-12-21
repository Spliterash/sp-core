package ru.spliterash.core.graphql

import java.util.UUID

/** The key of one relation of one parent: the arguments are part of it, parents with the same arguments are loaded together. */
data class RelationKey(val parent: UUID, val args: Map<String, Any?>)
