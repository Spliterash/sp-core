package ru.spliterash.core.security.principal

import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextImpl
import org.springframework.security.oauth2.jwt.Jwt
import java.util.UUID

/** Who calls: the account, if any, and the role names that decide the permissions. The permissions themselves are not stored here. */
data class SecurityPrincipal(val accountId: UUID?, val name: String?, val roles: Set<String>) {
    val anonymous: Boolean get() = accountId == null

    companion object {
        val ANONYMOUS = SecurityPrincipal(null, null, emptySet())
    }
}

/** The authentication the sp-core modules put into the security context. */
class PrincipalAuthentication(private val principal: SecurityPrincipal, private val credentials: Any? = null) : AbstractAuthenticationToken(emptyList<GrantedAuthority>()) {
    init {
        isAuthenticated = !principal.anonymous
    }

    override fun getPrincipal(): SecurityPrincipal = principal
    override fun getCredentials(): Any? = credentials
}

/** How the application turns a token into a principal, and an account id into one for work that has no request. */
interface PrincipalResolver {
    /** Called for every verified token; the application may find or create its account and replace the roles. */
    fun fromJwt(jwt: Jwt, tokenRoles: Set<String>): SecurityPrincipal

    /** The principal of an account with the roles it has now, or null when the account does not exist. */
    fun byAccountId(accountId: UUID): SecurityPrincipal?
}

/** Takes the account from `sub` and the roles from the token: for applications that keep no roles of their own. */
class TokenPrincipalResolver : PrincipalResolver {
    override fun fromJwt(jwt: Jwt, tokenRoles: Set<String>) = SecurityPrincipal(UUID.fromString(jwt.subject), jwt.getClaimAsString("preferred_username"), tokenRoles)

    override fun byAccountId(accountId: UUID): SecurityPrincipal? = null
}

/** The principal of the current thread; anything that is not an authentication of ours, or no authentication, is anonymous. */
object CurrentPrincipal {
    fun get(): SecurityPrincipal = of(SecurityContextHolder.getContext().authentication)

    fun of(authentication: Authentication?): SecurityPrincipal = when {
        authentication == null || authentication is AnonymousAuthenticationToken -> SecurityPrincipal.ANONYMOUS
        authentication.principal is SecurityPrincipal -> authentication.principal as SecurityPrincipal
        else -> SecurityPrincipal.ANONYMOUS
    }
}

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
