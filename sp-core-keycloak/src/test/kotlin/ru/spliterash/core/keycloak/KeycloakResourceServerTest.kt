package ru.spliterash.core.keycloak

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import ru.spliterash.core.test.TestTokens
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

@SpringBootTest(classes = [KeycloakTestApp::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class KeycloakResourceServerTest {
    @LocalServerPort
    var port: Int = 0

    @org.springframework.beans.factory.annotation.Autowired
    lateinit var admin: org.springframework.beans.factory.ObjectProvider<KeycloakAdminClient>

    private val http = HttpClient.newHttpClient()

    @Test
    fun `without client-id there is no Admin client and the application starts`() {
        assertThat(admin.getIfAvailable()).isNull()
    }

    private fun query(token: String?, document: String = "{ whoami }"): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port/graphql")).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"$document\"}"))
        token?.let { request.header("Authorization", "Bearer $it") }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    @Test
    fun `no token is an anonymous caller and the operation runs`() {
        val response = query(null)
        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains("null|")
    }

    @Test
    fun `a valid token gives the account and the roles of the realm and of the listed client`() {
        val id = UUID.randomUUID()
        val token = tokens.token(id, listOf("moderator"), extra = mapOf("resource_access" to mapOf("admin" to mapOf("roles" to listOf("admin")), "other" to mapOf("roles" to listOf("hidden")))))
        val response = query(token)
        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains("$id|admin,moderator")
    }

    @Test
    fun `an expired token, a foreign audience, a foreign key and a subject that is not an account are 401 even for an anonymous operation`() {
        assertThat(query(tokens.token(UUID.randomUUID(), expiresIn = Duration.ofMinutes(-10))).statusCode()).describedAs("expired").isEqualTo(401)
        assertThat(query(tokens.token(UUID.randomUUID(), audience = "somebody-else")).statusCode()).describedAs("audience").isEqualTo(401)
        assertThat(query(TestTokens(issuer = tokens.issuer).token(UUID.randomUUID())).statusCode()).describedAs("signature").isEqualTo(401)
        assertThat(query(tokens.token(null, subject = "not-a-uuid")).statusCode()).describedAs("subject").isEqualTo(401)
        assertThat(query("garbage").statusCode()).describedAs("garbage").isEqualTo(401)
    }

    // ---- WebSocket

    private class Client {
        val messages = CopyOnWriteArrayList<String>()
        val closed = CompletableFuture<Int>()
        lateinit var socket: WebSocket

        val listener = object : WebSocket.Listener {
            override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                messages += data.toString()
                webSocket.request(1)
                return null
            }

            override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
                closed.complete(statusCode)
                return null
            }
        }
    }

    private fun connect(token: String?): Client {
        val client = Client()
        client.socket = HttpClient.newHttpClient().newWebSocketBuilder().subprotocols("graphql-transport-ws")
            .buildAsync(URI("ws://localhost:$port/graphql"), client.listener).get(10, TimeUnit.SECONDS)
        client.socket.request(1)
        val payload = token?.let { ",\"payload\":{\"Authorization\":\"Bearer $it\"}" } ?: ""
        client.socket.sendText("{\"type\":\"connection_init\"$payload}", true)
        return client
    }

    private fun Client.await(part: String) {
        val deadline = System.currentTimeMillis() + 10_000
        while (messages.none { part in it } && !closed.isDone && System.currentTimeMillis() < deadline) Thread.sleep(50)
    }

    @Test
    fun `a subscription over the WebSocket runs as the account of connection_init`() {
        val id = UUID.randomUUID()
        val client = connect(tokens.token(id, listOf("moderator")))
        client.await("connection_ack")
        client.socket.sendText("{\"id\":\"1\",\"type\":\"subscribe\",\"payload\":{\"query\":\"subscription { identity }\"}}", true)
        client.await("$id|moderator")
        assertThat(client.messages.joinToString()).contains("connection_ack").contains("$id|moderator")
        client.socket.sendClose(1000, "done")
    }

    @Test
    fun `a connection without a token is anonymous`() {
        val client = connect(null)
        client.await("connection_ack")
        client.socket.sendText("{\"id\":\"1\",\"type\":\"subscribe\",\"payload\":{\"query\":\"subscription { identity }\"}}", true)
        client.await("null|")
        assertThat(client.messages.joinToString()).contains("null|")
        client.socket.sendClose(1000, "done")
    }

    @Test
    fun `an invalid token closes the connection with 4403`() {
        val client = connect(tokens.token(UUID.randomUUID(), audience = "somebody-else"))
        assertThat(client.closed.get(10, TimeUnit.SECONDS)).isEqualTo(4403)
    }

    @Test
    fun `an established connection stays open after token expiry, while a new subscribe closes with 4403`() {
        query(null) // the first call reads the discovery document of the issuer
        val id = UUID.randomUUID()
        val client = connect(tokens.token(id, listOf("moderator"), expiresIn = Duration.ofSeconds(2)))
        client.await("connection_ack")
        assertThat(client.messages.joinToString()).contains("connection_ack")

        // A subscription opened before expiry works, and the server does not tear down the socket once exp passes.
        client.socket.sendText("{\"id\":\"1\",\"type\":\"subscribe\",\"payload\":{\"query\":\"subscription { identity }\"}}", true)
        client.await("$id|moderator")
        assertThat(client.messages.joinToString()).contains("$id|moderator")

        Thread.sleep(2500)
        assertThat(client.closed.isDone).isFalse()
        client.socket.sendText("{\"type\":\"ping\"}", true)
        client.await("\"pong\"")
        assertThat(client.messages.joinToString()).contains("\"pong\"")
        assertThat(client.closed.isDone).isFalse()

        // Starting a new subscribe after exp closes the socket with non-fatal 4403 so graphql-ws clients refresh and reconnect.
        client.socket.sendText("{\"id\":\"2\",\"type\":\"subscribe\",\"payload\":{\"query\":\"subscription { identity }\"}}", true)
        assertThat(client.closed.get(10, TimeUnit.SECONDS)).isEqualTo(4403)
    }

    companion object {
        private val wiremock = WireMockServer(options().dynamicPort()).also { it.start() }
        private val issuer get() = "http://localhost:" + wiremock.port() + "/realms/test"
        val tokens: TestTokens by lazy { TestTokens(issuer = issuer) }

        init {
            wiremock.stubFor(
                get(urlEqualTo("/realms/test/.well-known/openid-configuration")).willReturn(
                    aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"issuer\":\"" + issuer + "\",\"jwks_uri\":\"" + issuer + "/protocol/openid-connect/certs\",\"subject_types_supported\":[\"public\"],\"id_token_signing_alg_values_supported\":[\"RS256\"],\"response_types_supported\":[\"code\"]}"),
                ),
            )
            wiremock.stubFor(get(urlEqualTo("/realms/test/protocol/openid-connect/certs")).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(tokens.jwks)))
        }

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri") { issuer }
            registry.add("sp-core.keycloak.audience") { "backend" }
            registry.add("sp-core.keycloak.role-clients") { "admin" }
            registry.add("spring.graphql.websocket.path") { "/graphql" }
        }

        @JvmStatic
        @AfterAll
        fun stop() = wiremock.stop()
    }
}
