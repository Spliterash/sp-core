package ru.spliterash.core.keycloak

import org.springframework.http.HttpStatus
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService
import org.springframework.security.oauth2.client.registration.ClientRegistration
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.util.UUID

/** A user of the realm, as far as sp-core needs it. */
data class KeycloakUser(
    val id: UUID,
    val username: String?,
    val email: String?,
    val firstName: String?,
    val lastName: String?,
    /** User attributes of the realm (a registration field such as a referral code lands here). */
    val attributes: Map<String, List<String>> = emptyMap(),
)

/** Keycloak could not answer: no connection, a timeout or a server error. A missing user is not an error. */
class KeycloakUnavailableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** The Admin API of Keycloak. */
interface KeycloakAdminClient {
    /** The user, or null when the realm has no such user. */
    fun findUser(id: UUID): KeycloakUser?
}

/**
 * Calls the Admin API on a Spring [RestClient]; the access token of the client credentials comes from Spring Security's OAuth2
 * client, which keeps it until it expires, so a series of calls asks for one token.
 */
class RestKeycloakAdminClient(private val admin: KeycloakProperties.Admin) : KeycloakAdminClient {
    private val client: RestClient

    init {
        val baseUrl = requireNotNull(admin.baseUrl) { "sp-core.keycloak.admin.base-url is required with client-id" }.trimEnd('/')
        val realm = requireNotNull(admin.realm) { "sp-core.keycloak.admin.realm is required with client-id" }
        val registration = ClientRegistration.withRegistrationId(REGISTRATION)
            .clientId(requireNotNull(admin.clientId)).clientSecret(requireNotNull(admin.clientSecret) { "sp-core.keycloak.admin.client-secret is required with client-id" })
            .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
            .tokenUri("$baseUrl/realms/$realm/protocol/openid-connect/token")
            .build()
        val repository = InMemoryClientRegistrationRepository(registration)
        val manager = AuthorizedClientServiceOAuth2AuthorizedClientManager(repository, InMemoryOAuth2AuthorizedClientService(repository))
        val interceptor = OAuth2ClientHttpRequestInterceptor(manager).also { it.setClientRegistrationIdResolver { REGISTRATION } }
        val factory = SimpleClientHttpRequestFactory().also {
            it.setConnectTimeout(admin.connectTimeout)
            it.setReadTimeout(admin.readTimeout)
        }
        client = RestClient.builder().baseUrl("$baseUrl/admin/realms/$realm").requestFactory(factory).requestInterceptor(interceptor).build()
    }

    override fun findUser(id: UUID): KeycloakUser? = try {
        client.get().uri("/users/{id}", id).retrieve().body(UserRepresentation::class.java)?.let {
            KeycloakUser(id, it.username, it.email, it.firstName, it.lastName, it.attributes.orEmpty())
        }
    } catch (e: HttpClientErrorException) {
        if (e.statusCode == HttpStatus.NOT_FOUND) null else throw KeycloakUnavailableException("Keycloak refused the request: " + e.statusCode, e)
    } catch (e: RestClientException) {
        throw KeycloakUnavailableException("Keycloak is not available: " + e.message, e)
    } catch (e: org.springframework.security.oauth2.client.ClientAuthorizationException) {
        throw KeycloakUnavailableException("Keycloak did not give a token: " + e.message, e)
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    internal class UserRepresentation {
        var username: String? = null
        var email: String? = null
        var firstName: String? = null
        var lastName: String? = null
        var attributes: Map<String, List<String>>? = null
    }

    private companion object {
        const val REGISTRATION = "keycloak-admin"
    }
}
