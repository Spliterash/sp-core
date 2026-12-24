package ru.spliterash.core.keycloak

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.matching
import com.github.tomakehurst.wiremock.client.WireMock.notContaining
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class KeycloakAdminClientTest {
    private val server = WireMockServer(options().dynamicPort())
    private val id = UUID.randomUUID()

    private fun client(readTimeout: Duration = Duration.ofSeconds(5), scope: String? = null) = OkHttpKeycloakAdminClient(KeycloakProperties.Admin().also {
        it.baseUrl = "http://localhost:" + server.port()
        it.realm = "test"
        it.clientId = "backend"
        it.clientSecret = "secret"
        it.readTimeout = readTimeout
        it.scope = scope
    })

    @BeforeEach
    fun start() {
        server.start()
        server.stubFor(
            post(urlEqualTo("/realms/test/protocol/openid-connect/token")).willReturn(
                aResponse().withHeader("Content-Type", "application/json").withBody("{\"access_token\":\"admin-token\",\"token_type\":\"Bearer\",\"expires_in\":300}"),
            ),
        )
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `finds a user with the client credentials token, and asks for the token once for a series of calls`() {
        server.stubFor(
            get(urlEqualTo("/admin/realms/test/users/$id")).withHeader("Authorization", equalTo("Bearer admin-token")).willReturn(
                aResponse().withHeader("Content-Type", "application/json").withBody("{\"id\":\"$id\",\"username\":\"steve\",\"email\":\"steve@example.com\",\"enabled\":true,\"extra\":1}"),
            ),
        )
        val client = client()
        repeat(3) { assertThat(client.findUser(id)).isEqualTo(KeycloakUser(id, "steve", "steve@example.com", null, null)) }
        server.verify(1, postRequestedFor(urlEqualTo("/realms/test/protocol/openid-connect/token")))
    }

    @Test
    fun `the token request carries the scope only when it is set`() {
        val token = urlEqualTo("/realms/test/protocol/openid-connect/token")
        server.stubFor(get(urlEqualTo("/admin/realms/test/users/$id")).willReturn(aResponse().withStatus(404)))
        client().findUser(id)
        server.verify(1, postRequestedFor(token).withRequestBody(notContaining("scope=")))
        client(scope = "openid keycloak_admin").findUser(id)
        server.verify(1, postRequestedFor(token).withRequestBody(matching(".*scope=openid(%20|\\+)keycloak_admin.*")))
    }

    @Test
    fun `a missing user is null, not an error`() {
        server.stubFor(get(urlEqualTo("/admin/realms/test/users/$id")).willReturn(aResponse().withStatus(404)))
        assertThat(client().findUser(id)).isNull()
    }

    @Test
    fun `a timeout and a server error are KeycloakUnavailableException`() {
        server.stubFor(get(urlEqualTo("/admin/realms/test/users/$id")).willReturn(aResponse().withFixedDelay(1500).withStatus(200).withBody("{}")))
        assertThatThrownBy { client(readTimeout = Duration.ofMillis(300)).findUser(id) }.isInstanceOf(KeycloakUnavailableException::class.java)
        server.stubFor(get(urlEqualTo("/admin/realms/test/users/$id")).willReturn(aResponse().withStatus(503)))
        assertThatThrownBy { client().findUser(id) }.isInstanceOf(KeycloakUnavailableException::class.java)
    }

    @Test
    fun `a refused token is KeycloakUnavailableException`() {
        server.stubFor(post(urlEqualTo("/realms/test/protocol/openid-connect/token")).willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/json").withBody("{\"error\":\"unauthorized_client\"}")))
        assertThatThrownBy { client().findUser(id) }.isInstanceOf(KeycloakUnavailableException::class.java)
    }

    @Test
    fun `logs out a user, treats 404 as no-op, and fails on 503`() {
        server.stubFor(
            post(urlEqualTo("/admin/realms/test/users/$id/logout"))
                .withHeader("Authorization", equalTo("Bearer admin-token"))
                .willReturn(aResponse().withStatus(204)),
        )
        client().logoutUser(id)
        server.verify(1, postRequestedFor(urlEqualTo("/admin/realms/test/users/$id/logout")))

        server.stubFor(post(urlEqualTo("/admin/realms/test/users/$id/logout")).willReturn(aResponse().withStatus(404)))
        client().logoutUser(id)

        server.stubFor(post(urlEqualTo("/admin/realms/test/users/$id/logout")).willReturn(aResponse().withStatus(503)))
        assertThatThrownBy { client().logoutUser(id) }.isInstanceOf(KeycloakUnavailableException::class.java)
    }

    @Test
    fun `derives admin base-url and realm from real-uri or issuer-uri`() {
        assertThat(KeycloakRealmUri.parse("https://auth.example.com/realms/cherrypizza/")).isEqualTo("https://auth.example.com" to "cherrypizza")
        assertThat(KeycloakRealmUri.parse("http://keycloak:8080/auth/realms/main")).isEqualTo("http://keycloak:8080/auth" to "main")
    }
}
