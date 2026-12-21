package ru.spliterash.core.security.principal

import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder

/** The principal of the current thread; anything that is not an authentication of ours, or no authentication, is anonymous. */
object CurrentPrincipal {
    fun get(): SecurityPrincipal = of(SecurityContextHolder.getContext().authentication)

    fun of(authentication: Authentication?): SecurityPrincipal = when {
        authentication == null || authentication is AnonymousAuthenticationToken -> SecurityPrincipal.ANONYMOUS
        authentication.principal is SecurityPrincipal -> authentication.principal as SecurityPrincipal
        else -> SecurityPrincipal.ANONYMOUS
    }
}
