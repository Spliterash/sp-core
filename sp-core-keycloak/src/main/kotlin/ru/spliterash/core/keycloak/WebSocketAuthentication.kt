package ru.spliterash.core.keycloak

import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.scheduling.TaskScheduler
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextImpl
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketHandler
import org.springframework.web.socket.WebSocketMessage
import org.springframework.web.socket.handler.WebSocketHandlerDecorator
import org.springframework.web.socket.server.HandshakeHandler
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler
import org.springframework.web.socket.WebSocketSession
import io.micrometer.context.ContextSnapshot
import io.micrometer.context.ContextSnapshotFactory
import org.aopalliance.intercept.MethodInterceptor
import org.springframework.aop.framework.ProxyFactory
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import ru.spliterash.core.security.principal.JwtRoles
import ru.spliterash.core.security.principal.PrincipalAuthentication
import ru.spliterash.core.security.principal.PrincipalResolver
import ru.spliterash.core.security.principal.SecurityPrincipal
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ScheduledFuture

/**
 * Puts the authentication around the GraphQL WebSocket handler of Spring. The handler builds its request handler around itself, so the
 * bean is proxied only to replace that request handler with one that holds the authenticating decorator; the bean keeps its type.
 */
class WebSocketAuthenticationPostProcessor(
    private val decoder: () -> JwtDecoder,
    private val resolver: () -> PrincipalResolver,
    private val properties: KeycloakProperties,
    private val scheduler: TaskScheduler,
) : BeanPostProcessor {
    override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
        if (bean.javaClass.name != "org.springframework.graphql.server.webmvc.GraphQlWebSocketHandler") return bean
        return ProxyFactory(bean).also { factory ->
            factory.isProxyTargetClass = true
            factory.addAdvice(MethodInterceptor { call ->
                val result = call.proceed()
                if (call.method.name != "initWebSocketHttpRequestHandler" || result !is WebSocketHttpRequestHandler) return@MethodInterceptor result
                val authenticating = WebSocketAuthentication(bean as WebSocketHandler, decoder, resolver, properties.roleClients, scheduler)
                WebSocketHttpRequestHandler(authenticating, call.arguments[0] as HandshakeHandler).also { it.setHandshakeInterceptors(result.handshakeInterceptors) }
            })
        }.proxy
    }
}

/**
 * The token of a GraphQL WebSocket connection travels in the payload of `connection_init` (`Authorization: Bearer …`), because a browser
 * cannot set headers on a WebSocket. A bad token closes the connection with 4401; a good one is remembered, applied to every message of
 * the connection, and the connection is closed with 4401 when the token expires. A connection with no token is anonymous.
 */
class WebSocketAuthentication(
    delegate: WebSocketHandler,
    private val decoder: () -> JwtDecoder,
    private val resolver: () -> PrincipalResolver,
    private val roleClients: List<String>,
    private val scheduler: TaskScheduler,
) : WebSocketHandlerDecorator(delegate) {
    private val mapper = JsonMapper.builder().build()

    override fun handleMessage(session: WebSocketSession, message: WebSocketMessage<*>) {
        if (message is TextMessage && isConnectionInit(message.payload)) {
            if (!authenticate(session, message.payload)) return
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

    override fun afterConnectionClosed(session: WebSocketSession, closeStatus: CloseStatus) {
        (session.attributes.remove(EXPIRY) as? ScheduledFuture<*>)?.cancel(false)
        super.afterConnectionClosed(session, closeStatus)
    }

    private fun isConnectionInit(text: String) = text.contains("connection_init") && runCatching { mapper.readTree(text).get("type")?.asString() == "connection_init" }.getOrDefault(false)

    private fun authenticate(session: WebSocketSession, text: String): Boolean {
        val header = mapper.readTree(text).get("payload")?.let { it.get("Authorization") ?: it.get("authorization") }?.asString() ?: return true
        val token = header.removePrefix("Bearer ").trim()
        val jwt: Jwt
        val principal: SecurityPrincipal
        try {
            jwt = decoder().decode(token)
            UUID.fromString(jwt.subject)
            principal = resolver().fromJwt(jwt, JwtRoles.of(jwt, roleClients))
        } catch (e: Exception) {
            session.close(CloseStatus(CLOSE_UNAUTHORIZED, "Unauthorized"))
            return false
        }
        session.attributes[PRINCIPAL] = principal
        jwt.expiresAt?.let { exp ->
            session.attributes[EXPIRY] = scheduler.schedule({ runCatching { session.close(CloseStatus(CLOSE_UNAUTHORIZED, "Token expired")) } }, maxOf(exp, Instant.now()))
        }
        return true
    }

    companion object {
        /** The close code of a connection whose token is missing, invalid or expired. */
        const val CLOSE_UNAUTHORIZED = 4401
        private const val PRINCIPAL = "spcore.principal"
        private const val EXPIRY = "spcore.expiry"
        private const val SNAPSHOT_REFRESHED = "spcore.snapshot"
        private val SNAPSHOT = ContextSnapshot::class.java.name
    }
}
