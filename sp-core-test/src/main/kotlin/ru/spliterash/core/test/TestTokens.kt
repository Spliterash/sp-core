package ru.spliterash.core.test

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.KeyUse
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.UUID

/** A test key pair and the tokens it signs, shaped like Keycloak's: `sub` is the account, `realm_access.roles` the roles. */
class TestTokens(val issuer: String = "http://localhost/realms/test", val audience: String = "backend") {
    private val key: RSAKey = RSAKeyGenerator(2048).keyUse(KeyUse.SIGNATURE).keyID("sp-core-test").generate()

    /** The public part, as a JWKS document for a server to publish. */
    val jwks: String get() = JWKSet(key.toPublicJWK()).toString()

    val decoder: JwtDecoder = NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build()

    fun token(
        accountId: UUID?,
        roles: Collection<String> = emptyList(),
        expiresIn: Duration = Duration.ofMinutes(5),
        audience: String = this.audience,
        subject: String? = accountId?.toString(),
        extra: Map<String, Any> = emptyMap(),
    ): String {
        val claims = JWTClaimsSet.Builder().issuer(issuer).audience(audience).issueTime(Date.from(Instant.now())).expirationTime(Date.from(Instant.now().plus(expiresIn)))
        subject?.let { claims.subject(it) }
        claims.claim("realm_access", mapOf("roles" to roles.toList()))
        extra.forEach { (k, v) -> claims.claim(k, v) }
        return SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.keyID).build(), claims.build()).apply { sign(RSASSASigner(key)) }.serialize()
    }
}
