package ru.spliterash.core.graphql.api

import ru.spliterash.core.annotations.Patch
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Helpers of the generated input decoders. GraphQL has coerced the scalars already; this only turns them into Kotlin types. A template passes stored JSON instead, where an id, a moment and a duration are strings. */
object Decode {
    val string: Convert<String> = { raw, p, v -> if (raw is String) raw else invalid(p, v, "a string") }
    val int: Convert<Int> = { raw, p, v -> if (raw is Number) raw.toInt() else invalid(p, v, "an integer") }
    val long: Convert<Long> = { raw, p, v -> if (raw is Number) raw.toLong() else invalid(p, v, "a long") }
    val double: Convert<Double> = { raw, p, v -> if (raw is Number) raw.toDouble() else invalid(p, v, "a number") }
    val boolean: Convert<Boolean> = { raw, p, v -> if (raw is Boolean) raw else invalid(p, v, "a boolean") }
    val instant: Convert<Instant> = { raw, p, v -> raw as? Instant ?: (raw as? String)?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: invalid(p, v, "an instant") }
    val duration: Convert<Duration> = { raw, p, v -> raw as? Duration ?: (raw as? String)?.let { runCatching { Duration.parse(it) }.getOrNull() } ?: invalid(p, v, "a duration") }
    val uuid: Convert<UUID> = { raw, p, v ->
        when (raw) {
            is UUID -> raw
            is String -> runCatching { UUID.fromString(raw) }.getOrNull() ?: invalid(p, v, "an id (UUID)")
            else -> invalid(p, v, "an id (UUID)")
        }
    }

    fun <E : Enum<E>> enumOf(entries: List<E>): Convert<E> = { raw, p, v ->
        val name = (raw as? Enum<*>)?.name ?: raw.toString()
        entries.firstOrNull { it.name == name } ?: invalid(p, v, "one of ${entries.joinToString { it.name }}")
    }

    fun <T : Any> list(element: Convert<T>): Convert<List<T>> = { raw, p, v ->
        if (raw !is List<*>) invalid(p, v, "a list") else {
            val before = v.size
            val out = raw.mapIndexedNotNull { i, item -> if (item == null) null.also { v.add(p + i.toString(), "notNull", "must not be null") } else element(item, p + i.toString(), v) }
            if (v.size == before) out else null
        }
    }

    /** The value of an object input: a map whose keys are the field names. */
    fun map(raw: Any, path: List<String>, v: Violations): Map<*, *>? = raw as? Map<*, *> ?: invalid(path, v, "an object")

    /**
     * The field [key] of [args]: [Patch.Absent] when it is not there, [Patch.Set] with the converted value otherwise. An explicit
     * null for a non-null field is a \`notNull\` violation; a value that cannot be converted adds its own violation and counts as absent.
     */
    fun <T : Any> patch(args: Map<*, *>, key: String, path: List<String>, nullable: Boolean, v: Violations, convert: Convert<T>): Patch<T?> {
        if (!args.containsKey(key)) return Patch.Absent
        val raw = args[key]
        if (raw == null) {
            if (!nullable) v.add(path, "notNull", "must not be null") else return Patch.Set(null)
            return Patch.Absent
        }
        val value = convert(raw, path, v) ?: return Patch.Absent
        return Patch.Set(value)
    }

    /** Like [patch] for a non-null field: an explicit null is a violation and counts as absent. */
    fun <T : Any> patchNotNull(args: Map<*, *>, key: String, path: List<String>, v: Violations, convert: Convert<T>): Patch<T> {
        val p = patch(args, key, path, false, v, convert)
        @Suppress("UNCHECKED_CAST")
        return p as Patch<T>
    }

    /** A field the client must send (a \`lateinit\` property on create); null when it is missing or invalid, with the violation recorded. */
    fun <T : Any> required(args: Map<*, *>, key: String, path: List<String>, v: Violations, convert: Convert<T>): T? {
        val before = v.size
        val patch = patch(args, key, path, false, v, convert)
        if (patch is Patch.Set) return patch.value
        if (v.size == before) v.add(path, "required", "is required")
        return null
    }

    private fun <T> invalid(path: List<String>, v: Violations, expected: String): T? {
        v.add(path, "invalid", "must be $expected")
        return null
    }
}
