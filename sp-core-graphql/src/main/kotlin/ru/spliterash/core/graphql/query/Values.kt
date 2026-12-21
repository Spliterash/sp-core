package ru.spliterash.core.graphql.query

import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Converts a value from the GraphQL layer or a cursor to the Java type of an entity property. */
internal object Values {
    @Suppress("UNCHECKED_CAST")
    fun convert(value: Any?, type: Class<*>): Any? = when {
        value == null -> null
        type.isEnum -> if (type.isInstance(value)) value else java.lang.Enum.valueOf(type as Class<out Enum<*>>, value.toString())
        type == UUID::class.java -> if (value is UUID) value else UUID.fromString(value.toString())
        type == Instant::class.java -> if (value is Instant) value else Instant.parse(value.toString())
        type == Duration::class.java -> if (value is Duration) value else Duration.parse(value.toString())
        type == Int::class.javaObjectType || type == Int::class.javaPrimitiveType -> (value as? Number)?.toInt() ?: value.toString().toInt()
        type == Long::class.javaObjectType || type == Long::class.javaPrimitiveType -> (value as? Number)?.toLong() ?: value.toString().toLong()
        type == Double::class.javaObjectType || type == Double::class.javaPrimitiveType -> (value as? Number)?.toDouble() ?: value.toString().toDouble()
        type == Boolean::class.javaObjectType || type == Boolean::class.javaPrimitiveType -> value as? Boolean ?: value.toString().toBoolean()
        else -> value
    }
}
