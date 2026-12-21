package ru.spliterash.core.keycloak

import com.nimbusds.jwt.JWTParser
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import java.time.Instant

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
