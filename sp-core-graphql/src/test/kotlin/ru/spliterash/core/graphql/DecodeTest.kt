package ru.spliterash.core.graphql

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import ru.spliterash.core.graphql.api.Decode
import ru.spliterash.core.graphql.api.Violations
import java.time.Duration
import java.time.Instant

class DecodeTest {
    @Test
    fun `moments and durations are read both coerced and as stored JSON strings`() {
        val v = Violations()
        assertEquals(Duration.ofDays(3), Decode.duration("PT72H", emptyList(), v))
        assertEquals(Duration.ofDays(3), Decode.duration(Duration.ofDays(3), emptyList(), v))
        assertEquals(Instant.EPOCH, Decode.instant("1970-01-01T00:00:00Z", emptyList(), v))
        assertEquals(0, v.size)
        assertNull(Decode.duration("soon", listOf("expire"), v))
        assertNull(Decode.instant(5, listOf("at"), v))
        assertEquals(listOf("invalid", "invalid"), v.toList().map { it.code })
    }
}
