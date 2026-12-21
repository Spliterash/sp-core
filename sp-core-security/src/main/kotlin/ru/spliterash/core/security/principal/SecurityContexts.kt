package ru.spliterash.core.security.principal

import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextImpl
import java.util.UUID

/** Runs work for an account without a request: a scheduled operation, a job. */
class SecurityContexts(private val resolver: PrincipalResolver) {
    /** Roles are loaded now, not when the work was planned. A missing account is denied; the context of the thread is restored afterwards. */
    fun <T> runAs(accountId: UUID?, block: () -> T): T {
        val principal = if (accountId == null) SecurityPrincipal.ANONYMOUS
        else resolver.byAccountId(accountId) ?: throw org.springframework.security.access.AccessDeniedException("account $accountId does not exist")
        val previous = SecurityContextHolder.getContext()
        SecurityContextHolder.setContext(SecurityContextImpl(PrincipalAuthentication(principal)))
        try {
            return block()
        } finally {
            SecurityContextHolder.setContext(previous)
        }
    }
}
