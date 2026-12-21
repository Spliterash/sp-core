package ru.spliterash.core.graphql.api

import java.util.UUID

/** A connection with its own loading (`@Connection` in `Connections<Parent>`). */
class CustomConnection(
    val parent: String,
    val name: String,
    val child: String,
    val restricted: Boolean = false,
    val load: (List<Any>) -> Map<UUID, List<Any>>,
)
