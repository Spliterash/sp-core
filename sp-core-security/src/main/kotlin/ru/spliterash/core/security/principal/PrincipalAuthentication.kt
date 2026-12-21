package ru.spliterash.core.security.principal

import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.GrantedAuthority

/** The authentication the sp-core modules put into the security context. */
class PrincipalAuthentication(private val principal: SecurityPrincipal, private val credentials: Any? = null) : AbstractAuthenticationToken(emptyList<GrantedAuthority>()) {
    init {
        isAuthenticated = !principal.anonymous
    }

    override fun getPrincipal(): SecurityPrincipal = principal
    override fun getCredentials(): Any? = credentials
}
