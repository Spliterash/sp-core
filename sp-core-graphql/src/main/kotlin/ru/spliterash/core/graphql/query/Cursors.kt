package ru.spliterash.core.graphql.query

import ru.spliterash.core.graphql.InvalidCursorException
import java.security.MessageDigest
import java.util.Base64

/** One sort key: a property path (through to-one references) and the direction. */
internal class OrderKey(val chain: List<String>, val descending: Boolean) {
    val label get() = chain.joinToString(".") + if (descending) ":D" else ":A"
}

/**
 * A cursor holds the values of the sort keys of one row and a hash of the sorting it was made for, so a cursor of another
 * sorting is refused instead of silently misplacing the page. Format: base64url of hash;value;value…, values escaped.
 */
internal object Cursors {
    private const val NULL = "~"

    fun hash(keys: List<OrderKey>): String =
        MessageDigest.getInstance("SHA-256").digest(keys.joinToString("|") { it.label }.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    fun encode(keys: List<OrderKey>, values: List<Any?>): String {
        val text = hash(keys) + ";" + values.joinToString(";") { v -> if (v == null) NULL else "=" + escape(v.toString()) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
    }

    /** The raw (string) key values, or an InvalidCursorException. */
    fun decode(cursor: String, keys: List<OrderKey>): List<String?> {
        val text = try {
            String(Base64.getUrlDecoder().decode(cursor))
        } catch (_: IllegalArgumentException) {
            throw InvalidCursorException("The cursor is damaged")
        }
        val parts = text.split(';')
        if (parts.size != keys.size + 1) throw InvalidCursorException("The cursor does not belong to this sorting")
        if (parts[0] != hash(keys)) throw InvalidCursorException("The cursor was made for another sorting")
        return parts.drop(1).map { if (it == NULL) null else unescape(it.removePrefix("=")) }
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace(";", "\\s")

    private fun unescape(s: String) = s.replace("\\s", ";").replace("\\\\", "\\")
}
