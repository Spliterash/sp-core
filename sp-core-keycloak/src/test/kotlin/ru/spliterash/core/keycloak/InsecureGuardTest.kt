package ru.spliterash.core.keycloak

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.PlainJWT
import com.nimbusds.jwt.SignedJWT
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.annotation.Configuration
import org.springframework.security.oauth2.jwt.JwtDecoder
import java.util.Date
import java.util.UUID

class InsecureGuardTest {
    @Configuration
    class Empty

    private fun run(vararg args: String) = SpringApplicationBuilder(Empty::class.java).web(WebApplicationType.NONE).run("--spring.main.banner-mode=off", *args)

    @Test
    fun `app insecure without a development profile does not start`() {
        assertThatThrownBy { run("--app.insecure=true") }.hasMessageContaining("app.insecure=true").hasMessageContaining("dev, local")
        assertThatThrownBy { run("--app.insecure=true", "--spring.profiles.active=prod") }.hasMessageContaining("allowed only in the profiles")
        assertThatThrownBy { run("--app.insecure=true", "--spring.profiles.active=local,prod") }.hasMessageContaining("prod")
    }

    @Test
    fun `app insecure starts in the dev and local profiles`() {
        run("--app.insecure=true", "--spring.profiles.active=local").close()
        run("--app.insecure=true", "--spring.profiles.active=dev").close()
    }

    @Test
    fun `without the property any profile starts`() {
        run("--spring.profiles.active=prod").close()
        run().close()
    }

    @Test
    fun `the application in the local profile accepts an unsigned token`() {
        val id = UUID.randomUUID()
        val token = PlainJWT(JWTClaimsSet.Builder().subject(id.toString()).expirationTime(Date(System.currentTimeMillis() + 60_000)).build()).serialize()
        SpringApplicationBuilder(KeycloakTestApp::class.java).run("--server.port=0", "--app.insecure=true", "--spring.profiles.active=local", "--spring.graphql.http.path=/graphql").use { context ->
            val port = context.environment.getProperty("local.server.port")
            val request = java.net.http.HttpRequest.newBuilder(java.net.URI("http://localhost:$port/graphql")).header("Content-Type", "application/json").header("Authorization", "Bearer $token")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"query\":\"{ whoami }\"}")).build()
            val body = java.net.http.HttpClient.newHttpClient().send(request, java.net.http.HttpResponse.BodyHandlers.ofString()).body()
            assertThat(body).contains(id.toString())
        }
    }

    @Test
    fun `the insecure decoder reads a token without checking its signature`() {
        val id = UUID.randomUUID()
        val claims = JWTClaimsSet.Builder().subject(id.toString()).claim("realm_access", mapOf("roles" to listOf("admin"))).expirationTime(Date(System.currentTimeMillis() + 60_000)).build()
        val signedWithAnyKey = SignedJWT(JWSHeader(JWSAlgorithm.HS256), claims).also { it.sign(MACSigner(ByteArray(32) { 1 })) }.serialize()
        val unsigned = PlainJWT(claims).serialize()
        val decoder: JwtDecoder = InsecureJwtDecoder()
        assertThat(decoder.decode(signedWithAnyKey).subject).isEqualTo(id.toString())
        assertThat(decoder.decode(unsigned).subject).isEqualTo(id.toString())
        assertThatThrownBy { decoder.decode("garbage") }.isInstanceOf(org.springframework.security.oauth2.jwt.BadJwtException::class.java)
    }
}
