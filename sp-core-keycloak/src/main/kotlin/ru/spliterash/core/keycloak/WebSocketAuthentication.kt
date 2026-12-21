package ru.spliterash.core.keycloak

import io.micrometer.context.ContextSnapshot
import io.micrometer.context.ContextSnapshotFactory
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextImpl
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketHandler
import org.springframework.web.socket.WebSocketMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.handler.WebSocketHandlerDecorator
import ru.spliterash.core.security.principal.JwtRoles
import ru.spliterash.core.security.principal.PrincipalAuthentication
import ru.spliterash.core.security.principal.PrincipalResolver
import ru.spliterash.core.security.principal.SecurityPrincipal
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * Authenticates a `graphql-transport-ws` connection using the JWT from `connection_init` (`Authorization: Bearer …`).
 * Follows the `graphql-ws` specification:
 * - invalid or expired tokens on `connection_init` close the socket with non-fatal `4403: Forbidden`;
 * - established connections and active subscriptions are NOT closed on a server timer when `exp` passes;
 * - each new `subscribe` checks whether the session's JWT has expired and closes with `4403: Forbidden` if it has,
 *   letting compliant `graphql-ws` clients silently refresh the token and reconnect without dropping subscriptions.
 * A connection with no token is anonymous.
 */
class WebSocketAuthentication(
    delegate: WebSocketHandler,
    private val decoder: () -> JwtDecoder,
    private val resolver: () -> PrincipalResolver,
    private val roleClients: List<String>,
    private val clock: Clock = Clock.systemUTC(),
) : WebSocketHandlerDecorator(delegate) {
    private val mapper = JsonMapper.builder().build()

    override fun handleMessage(session: WebSocketSession, message: WebSocketMessage<*>) {
        if (message is TextMessage) {
            val root = runCatching { mapper.readTree(message.payload) }.getOrNull()
            when (root?.get("type")?.asString()) {
                "connection_init" -> if (!authenticate(session, root)) return
                "subscribe" -> if (!ensureNotExpired(session)) return
            }
        }
        val principal = session.attributes[PRINCIPAL] as? SecurityPrincipal ?: SecurityPrincipal.ANONYMOUS
        val previous = SecurityContextHolder.getContext()
        SecurityContextHolder.setContext(SecurityContextImpl(PrincipalAuthentication(principal)))
        try {
            // Spring GraphQL runs every message with the context captured at the handshake, which has no account: capture it again.
            if (session.attributes[PRINCIPAL] != null && session.attributes[SNAPSHOT_REFRESHED] == null) {
                session.attributes[SNAPSHOT] = ContextSnapshotFactory.builder().build().captureAll()
                session.attributes[SNAPSHOT_REFRESHED] = true
            }
            super.handleMessage(session, message)
        } finally {
            SecurityContextHolder.setContext(previous)
        }
    }

    private fun authenticate(session: WebSocketSession, root: JsonNode): Boolean {
        val header = root.get("payload")?.let { it.get("Authorization") ?: it.get("authorization") }?.asString() ?: return true
        val token = header.removePrefix("Bearer ").trim()
        val jwt: Jwt
        val principal: SecurityPrincipal
        try {
            jwt = decoder().decode(token)
            UUID.fromString(jwt.subject)
            principal = resolver().fromJwt(jwt, JwtRoles.of(jwt, roleClients))
        } catch (e: Exception) {
            session.close(CloseStatus(CLOSE_FORBIDDEN, "Forbidden"))
            return false
        }
        session.attributes[PRINCIPAL] = principal
        jwt.expiresAt?.let { session.attributes[EXPIRES_AT] = it }
        return true
    }

    private fun ensureNotExpired(session: WebSocketSession): Boolean {
        val exp = session.attributes[EXPIRES_AT] as? Instant ?: return true
        if (!exp.isAfter(clock.instant())) {
            session.close(CloseStatus(CLOSE_FORBIDDEN, "Forbidden"))
            return false
        }
        return true
    }

    companion object {
        /** Standard non-fatal `graphql-transport-ws` close code for rejected or expired authentication (`4403: Forbidden`). */
        const val CLOSE_FORBIDDEN = 4403
        private const val PRINCIPAL = "spcore.principal"
        private const val EXPIRES_AT = "spcore.expiresAt"
        private const val SNAPSHOT_REFRESHED = "spcore.snapshot"
        private val SNAPSHOT = ContextSnapshot::class.java.name
    }
}
