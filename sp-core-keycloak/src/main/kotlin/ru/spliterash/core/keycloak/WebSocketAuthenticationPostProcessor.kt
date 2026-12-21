package ru.spliterash.core.keycloak

import org.aopalliance.intercept.MethodInterceptor
import org.springframework.aop.framework.ProxyFactory
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.web.socket.WebSocketHandler
import org.springframework.web.socket.server.HandshakeHandler
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler
import ru.spliterash.core.security.principal.PrincipalResolver
import java.time.Clock

/**
 * Puts the authentication around the GraphQL WebSocket handler of Spring. The handler builds its request handler around itself, so the
 * bean is proxied only to replace that request handler with one that holds the authenticating decorator; the bean keeps its type.
 */
class WebSocketAuthenticationPostProcessor(
    private val decoder: () -> JwtDecoder,
    private val resolver: () -> PrincipalResolver,
    private val roleClients: () -> List<String>,
    private val clock: () -> Clock = { Clock.systemUTC() },
) : BeanPostProcessor {
    override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
        if (bean.javaClass.name != "org.springframework.graphql.server.webmvc.GraphQlWebSocketHandler") return bean
        return ProxyFactory(bean).also { factory ->
            factory.isProxyTargetClass = true
            factory.addAdvice(MethodInterceptor { call ->
                val result = call.proceed()
                if (call.method.name != "initWebSocketHttpRequestHandler" || result !is WebSocketHttpRequestHandler) return@MethodInterceptor result
                val authenticating = WebSocketAuthentication(bean as WebSocketHandler, decoder, resolver, roleClients(), clock())
                WebSocketHttpRequestHandler(authenticating, call.arguments[0] as HandshakeHandler).also { it.setHandshakeInterceptors(result.handshakeInterceptors) }
            })
        }.proxy
    }
}
