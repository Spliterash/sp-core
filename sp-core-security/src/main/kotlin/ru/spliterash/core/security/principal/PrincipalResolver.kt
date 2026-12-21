package ru.spliterash.core.security.principal

import org.springframework.security.oauth2.jwt.Jwt
import java.util.UUID

/** How the application turns a token into a principal, and an account id into one for work that has no request. */
interface PrincipalResolver {
    /** Called for every verified token; the application may find or create its account and replace the roles. */
    fun fromJwt(jwt: Jwt, tokenRoles: Set<String>): SecurityPrincipal

    /** The principal of an account with the roles it has now, or null when the account does not exist. */
    fun byAccountId(accountId: UUID): SecurityPrincipal?
}
