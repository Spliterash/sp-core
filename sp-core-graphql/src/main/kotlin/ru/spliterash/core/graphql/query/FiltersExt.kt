package ru.spliterash.core.graphql.query

import jakarta.persistence.criteria.Expression
import ru.spliterash.core.graphql.BadRequestException

@Suppress("UNCHECKED_CAST")
internal fun Expression<*>.cmp() = this as Expression<Comparable<Any>>

/** The value of the client as the operation needs it; a text that is not a value of [type] is the client's mistake. */
internal fun FilterOperation.converted(value: Any, type: Class<*>): Any = try {
    convert(value, type)
} catch (_: IllegalArgumentException) {
    throw BadRequestException("'$value' is not a valid ${type.simpleName}")
} catch (_: java.time.DateTimeException) {
    throw BadRequestException("'$value' is not a valid ${type.simpleName}")
}
