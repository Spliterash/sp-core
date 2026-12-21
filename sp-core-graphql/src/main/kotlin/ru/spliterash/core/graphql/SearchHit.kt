package ru.spliterash.core.graphql

import ru.spliterash.core.data.query.search
import java.util.UUID

/** One result of the global search; the entity is loaded in a batch only when it is selected. */
class SearchHit(val type: String, val id: UUID, val title: String, val score: Double)
