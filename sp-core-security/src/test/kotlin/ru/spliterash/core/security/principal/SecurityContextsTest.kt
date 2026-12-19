package ru.spliterash.core.security.principal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import java.util.UUID

class SecurityContextsTest {
    private val roles = HashMap<UUID, Set<String>>()

    private val contexts = SecurityContexts(object : PrincipalResolver {
        override fun fromJwt(jwt: Jwt, tokenRoles: Set<String>) = error("not used")
        override fun byAccountId(accountId: UUID) = roles[accountId]?.let { SecurityPrincipal(accountId, null, it) }
    })

    @Test
    fun `the block runs with the roles the account has now, and the context of the thread is restored`() {
        val id = UUID.randomUUID()
        val before = SecurityContextHolder.getContext()
        roles[id] = setOf("a")
        assertEquals(setOf("a"), contexts.runAs(id) { CurrentPrincipal.get().roles })
        roles[id] = setOf("b")
        assertEquals(setOf("b"), contexts.runAs(id) { CurrentPrincipal.get().roles })
        assertSame(before, SecurityContextHolder.getContext())
        assertEquals(SecurityPrincipal.ANONYMOUS, CurrentPrincipal.get())
    }

    @Test
    fun `a missing account is denied, the block does not run and the context is untouched`() {
        var ran = false
        val before = SecurityContextHolder.getContext()
        assertThrows(AccessDeniedException::class.java) { contexts.runAs(UUID.randomUUID()) { ran = true } }
        assertEquals(false, ran)
        assertSame(before, SecurityContextHolder.getContext())
    }

    @Test
    fun `the context is restored when the block fails, and no account means anonymous`() {
        val before = SecurityContextHolder.getContext()
        assertThrows(IllegalStateException::class.java) { contexts.runAs(null) { throw IllegalStateException() } }
        assertSame(before, SecurityContextHolder.getContext())
        assertEquals(true, contexts.runAs(null) { CurrentPrincipal.get().anonymous })
    }
}
