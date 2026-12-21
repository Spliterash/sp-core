package ru.spliterash.core.keycloak

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties
import org.springframework.context.annotation.Bean
import org.springframework.core.env.Environment
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtDecoders
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.SupplierJwtDecoder
import org.springframework.security.web.SecurityFilterChain
import ru.spliterash.core.security.config.SpCoreSecurityAutoConfiguration
import ru.spliterash.core.security.principal.PrincipalResolver
import ru.spliterash.core.security.principal.TokenPrincipalResolver

/**
 * Keycloak as the identity provider: tokens are verified as a resource server (a request without a token is anonymous, a bad token is
 * 401 even for an operation anonymous may run), the roles come from the token, and the Admin API client is there when it is configured.
 */
@AutoConfiguration(
    before = [SpCoreSecurityAutoConfiguration::class],
    beforeName = [
        "org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerAutoConfiguration",
        "org.springframework.boot.security.oauth2.server.resource.autoconfigure.web.OAuth2ResourceServerWebSecurityAutoConfiguration",
        "org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration",
    ],
)
@ConditionalOnClass(JwtDecoder::class, SecurityFilterChain::class)
@EnableConfigurationProperties(KeycloakProperties::class)
class KeycloakAutoConfiguration {
    private val log = LoggerFactory.getLogger(KeycloakAutoConfiguration::class.java)

    @Bean
    @ConditionalOnMissingBean
    fun spCorePrincipalResolver(): PrincipalResolver = TokenPrincipalResolver()

    @Bean
    @ConditionalOnMissingBean(JwtDecoder::class)
    fun spCoreJwtDecoder(environment: Environment, properties: KeycloakProperties, resource: OAuth2ResourceServerProperties): JwtDecoder {
        if (environment.getProperty(InsecureGuard.PROPERTY, Boolean::class.java, false)) {
            log.warn("app.insecure=true: the signature of tokens is NOT verified. Never use this outside a development environment.")
            return InsecureJwtDecoder()
        }
        val issuer = resource.jwt.issuerUri?.takeIf { it.isNotBlank() }
        val realUri = environment.getProperty(REAL_URI_PROPERTY)?.takeIf { it.isNotBlank() }
        val jwkSetUri = resource.jwt.jwkSetUri?.takeIf { it.isNotBlank() }
            ?: realUri?.let { "${it.trimEnd('/')}/protocol/openid-connect/certs" }
        require(issuer != null || jwkSetUri != null) {
            "spring.security.oauth2.resourceserver.jwt.issuer-uri or jwk-set-uri is required by sp-core-keycloak (or app.insecure=true in a development profile)"
        }
        val algorithms = resource.jwt.jwsAlgorithms.orEmpty().map { alg ->
            requireNotNull(SignatureAlgorithm.from(alg)) { "Unsupported JWS algorithm '$alg' in spring.security.oauth2.resourceserver.jwt.jws-algorithms" }
        }
        // Built lazily at the first token, so the application starts even when Keycloak is not up yet.
        return SupplierJwtDecoder {
            val decoder = if (jwkSetUri != null) {
                NimbusJwtDecoder.withJwkSetUri(jwkSetUri).apply {
                    algorithms.forEach { jwsAlgorithm(it) }
                }.build()
            } else {
                JwtDecoders.fromIssuerLocation<NimbusJwtDecoder>(issuer!!)
            }
            val validators = ArrayList<OAuth2TokenValidator<Jwt>>().apply {
                add(if (issuer != null) JwtValidators.createDefaultWithIssuer(issuer) else JwtValidators.createDefault())
                properties.audience?.let { add(AudienceValidator(it)) }
            }
            decoder.setJwtValidator(DelegatingOAuth2TokenValidator(validators))
            decoder
        }
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    fun spCoreKeycloakFilterChain(http: HttpSecurity, decoder: JwtDecoder, resolver: PrincipalResolver, properties: KeycloakProperties): SecurityFilterChain = http
        .csrf { it.disable() }
        .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
        .authorizeHttpRequests { it.anyRequest().permitAll() }
        .oauth2ResourceServer { rs -> rs.jwt { it.decoder(decoder).jwtAuthenticationConverter(KeycloakJwtConverter(resolver, properties.roleClients)) } }
        .build()

    @Bean
    @ConditionalOnProperty("sp-core.keycloak.admin.client-id")
    @ConditionalOnMissingBean(KeycloakAdminClient::class)
    fun spCoreKeycloakAdminClient(
        environment: Environment,
        properties: KeycloakProperties,
        resource: OAuth2ResourceServerProperties,
    ): KeycloakAdminClient {
        val admin = properties.admin
        if (admin.baseUrl.isNullOrBlank() || admin.realm.isNullOrBlank()) {
            val realmUri = environment.getProperty(REAL_URI_PROPERTY)?.takeIf { it.isNotBlank() }
                ?: resource.jwt.issuerUri?.takeIf { it.isNotBlank() }
            if (realmUri != null) {
                val (derivedBase, derivedRealm) = KeycloakRealmUri.parse(realmUri)
                if (admin.baseUrl.isNullOrBlank()) admin.baseUrl = derivedBase
                if (admin.realm.isNullOrBlank()) admin.realm = derivedRealm
            }
        }
        return OkHttpKeycloakAdminClient(admin)
    }

    private companion object {
        const val REAL_URI_PROPERTY = "spring.security.oauth2.resourceserver.jwt.real-uri"
    }

    /** The WebSocket of GraphQL: validates JWT on `connection_init` and checks `exp` on each new `subscribe` (non-fatal `4403: Forbidden`). */
    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = ["org.springframework.graphql.server.webmvc.GraphQlWebSocketHandler", "org.springframework.web.socket.WebSocketHandler"])
    class WebSocket {
        companion object {
            @Bean
            @JvmStatic
            fun spCoreWebSocketAuthentication(
                decoder: org.springframework.beans.factory.ObjectProvider<JwtDecoder>,
                resolver: org.springframework.beans.factory.ObjectProvider<PrincipalResolver>,
                properties: org.springframework.beans.factory.ObjectProvider<KeycloakProperties>,
                clock: org.springframework.beans.factory.ObjectProvider<java.time.Clock>,
            ): BeanPostProcessor =
                WebSocketAuthenticationPostProcessor(
                    { decoder.getObject() },
                    { resolver.getObject() },
                    { properties.getObject().roleClients },
                    { clock.getIfAvailable { java.time.Clock.systemUTC() } },
                )
        }
    }
}
