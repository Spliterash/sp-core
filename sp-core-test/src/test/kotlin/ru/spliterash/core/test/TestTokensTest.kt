package ru.spliterash.core.test

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.jwt.JwtValidationException
import ru.spliterash.core.security.principal.JwtRoles
import java.time.Duration
import java.util.UUID

class TestTokensTest {
    private val tokens = TestTokens()

    @Test
    fun `a signed token carries the account and the realm roles`() {
        val id = UUID.randomUUID()
        val jwt = tokens.decoder.decode(tokens.token(id, listOf("moderator")))
        assertEquals(id.toString(), jwt.subject)
        assertEquals(setOf("moderator"), JwtRoles.of(jwt))
    }

    @Test
    fun `a token of another key is not accepted`() {
        assertThrows(Exception::class.java) { tokens.decoder.decode(TestTokens().token(UUID.randomUUID())) }
    }

    @Test
    fun `client roles are read only for the listed clients`() {
        val jwt = tokens.decoder.decode(tokens.token(UUID.randomUUID(), listOf("a"), extra = mapOf("resource_access" to mapOf("admin" to mapOf("roles" to listOf("b")), "other" to mapOf("roles" to listOf("c"))))))
        assertEquals(setOf("a", "b"), JwtRoles.of(jwt, listOf("admin")))
    }
}
