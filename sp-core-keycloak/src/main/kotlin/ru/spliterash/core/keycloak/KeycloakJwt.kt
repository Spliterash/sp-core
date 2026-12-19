package ru.spliterash.core.keycloak

import com.nimbusds.jwt.JWTParser
import org.springframework.core.convert.converter.Converter
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import ru.spliterash.core.security.principal.JwtRoles
import ru.spliterash.core.security.principal.PrincipalAuthentication
import ru.spliterash.core.security.principal.PrincipalResolver
import java.time.Instant
import java.util.UUID

/** Turns a verified token into the principal of the request: the account is the `sub`, the roles are the ones of the token. */
class KeycloakJwtConverter(private val resolver: PrincipalResolver, private val roleClients: Collection<String>) : Converter<Jwt, AbstractAuthenticationToken> {
    override fun convert(jwt: Jwt): AbstractAuthenticationToken {
        // A token with a subject that is not an account must not be taken for an anonymous one.
        runCatching { UUID.fromString(jwt.subject) }.getOrElse { throw InvalidBearerTokenException("the subject of the token is not an account id") }
        return PrincipalAuthentication(resolver.fromJwt(jwt, JwtRoles.of(jwt, roleClients)), jwt)
    }
}

/** The token must be meant for this application: its `aud` contains [audience]. */
class AudienceValidator(private val audience: String) : OAuth2TokenValidator<Jwt> {
    override fun validate(token: Jwt): OAuth2TokenValidatorResult =
        if (token.audience?.contains(audience) == true) OAuth2TokenValidatorResult.success()
        else OAuth2TokenValidatorResult.failure(OAuth2Error("invalid_token", "the token is not meant for '$audience'", null))
}

/**
 * Reads a token without checking its signature, for a development environment without Keycloak. It exists only when
 * `app.insecure=true`, which [InsecureGuard] allows only in the `dev` and `local` profiles.
 */
class InsecureJwtDecoder : JwtDecoder {
    override fun decode(token: String): Jwt = try {
        val parsed = JWTParser.parse(token)
        val claims = parsed.jwtClaimsSet
        Jwt.withTokenValue(token)
            .headers { it.putAll(parsed.header.toJSONObject()) }
            .claims { it.putAll(claims.claims) }
            .issuedAt(claims.issueTime?.toInstant() ?: Instant.now())
            .expiresAt(claims.expirationTime?.toInstant() ?: Instant.now().plusSeconds(3600))
            .build()
    } catch (e: Exception) {
        throw BadJwtException("the token cannot be read: " + e.message, e)
    }
}
