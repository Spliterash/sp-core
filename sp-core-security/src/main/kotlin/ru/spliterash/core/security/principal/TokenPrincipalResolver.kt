package ru.spliterash.core.security.principal

import org.springframework.security.oauth2.jwt.Jwt
import java.util.UUID

/** Takes the account from `sub` and the roles from the token: for applications that keep no roles of their own. */
class TokenPrincipalResolver : PrincipalResolver {
    override fun fromJwt(jwt: Jwt, tokenRoles: Set<String>) = SecurityPrincipal(UUID.fromString(jwt.subject), jwt.getClaimAsString("preferred_username"), tokenRoles)

    override fun byAccountId(accountId: UUID): SecurityPrincipal? = null
}
