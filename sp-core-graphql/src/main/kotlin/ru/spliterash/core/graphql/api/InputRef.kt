package ru.spliterash.core.graphql.api

import java.util.UUID

/** A reference an input carries: the caller must be able to read the [target] it points to. */
class InputRef(val target: String, val id: UUID, val path: List<String>)
