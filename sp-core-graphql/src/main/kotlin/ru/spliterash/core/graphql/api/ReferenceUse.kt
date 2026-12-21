package ru.spliterash.core.graphql.api

import java.util.UUID

/** One id found in a JSON value of an entity, with where it was found. */
class ReferenceUse(val target: String, val id: UUID, val path: List<String>, val acyclic: Boolean)
