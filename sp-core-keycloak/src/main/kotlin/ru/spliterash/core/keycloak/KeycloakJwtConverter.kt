package ru.spliterash.core.keycloak

import org.springframework.core.convert.converter.Converter
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import ru.spliterash.core.security.principal.JwtRoles
import ru.spliterash.core.security.principal.PrincipalAuthentication
import ru.spliterash.core.security.principal.PrincipalResolver
import java.util.UUID

/** Turns a verified token into the principal of the request: the account is the `sub`, the roles are the ones of the token. */
class KeycloakJwtConverter(private val resolver: PrincipalResolver, private val roleClients: Collection<String>) : Converter<Jwt, AbstractAuthenticationToken> {
    override fun convert(jwt: Jwt): AbstractAuthenticationToken {
        // A token with a subject that is not an account must not be taken for an anonymous one.
        runCatching { UUID.fromString(jwt.subject) }.getOrElse { throw InvalidBearerTokenException("the subject of the token is not an account id") }
        return PrincipalAuthentication(resolver.fromJwt(jwt, JwtRoles.of(jwt, roleClients)), jwt)
    }
}
