package ru.spliterash.core.keycloak

import okhttp3.OkHttpClient
import retrofit2.Retrofit
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Calls the Keycloak Admin API using Retrofit 3 + OkHttp. The client-credentials access token is cached in memory until
 * shortly before its expiry and refreshed automatically on expiration or a 401 response.
 */
class OkHttpKeycloakAdminClient(
    admin: KeycloakProperties.Admin,
    private val clock: Clock = Clock.systemUTC(),
) : KeycloakAdminClient {
    private val realm: String = requireNotNull(admin.realm) { "sp-core.keycloak.admin.realm is required with client-id" }
    private val clientId: String = requireNotNull(admin.clientId) { "sp-core.keycloak.admin.client-id is required" }
    private val clientSecret: String = requireNotNull(admin.clientSecret) { "sp-core.keycloak.admin.client-secret is required with client-id" }
    private val scope: String? = admin.scope?.takeIf { it.isNotBlank() }
    private val api: KeycloakAdminApi
    private val lock = ReentrantLock()
    private var cachedToken: String? = null
    private var tokenExpiresAt: Instant = Instant.EPOCH

    init {
        val baseUrl = requireNotNull(admin.baseUrl) { "sp-core.keycloak.admin.base-url is required with client-id" }.trimEnd('/') + "/"
        val http = OkHttpClient.Builder()
            .connectTimeout(admin.connectTimeout)
            .readTimeout(admin.readTimeout)
            .build()
        val mapper = JsonMapper.builder()
            .addModule(kotlinModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build()
        api = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(http)
            .addConverterFactory(KeycloakJsonConverterFactory(mapper))
            .build()
            .create(KeycloakAdminApi::class.java)
    }

    override fun findUser(id: UUID): KeycloakUser? {
        var token = accessToken(forceRefresh = false)
        var response = executeFindUser(id, token)
        if (response.code() == 401) {
            token = accessToken(forceRefresh = true)
            response = executeFindUser(id, token)
        }
        if (response.code() == 404) return null
        if (!response.isSuccessful) {
            throw KeycloakUnavailableException("Keycloak refused the request: HTTP ${response.code()}")
        }
        val body = response.body() ?: return null
        return KeycloakUser(id, body.username, body.email, body.firstName, body.lastName, body.attributes.orEmpty())
    }

    private fun executeFindUser(id: UUID, token: String) = try {
        api.findUser(realm, id, "Bearer $token").execute()
    } catch (e: IOException) {
        throw KeycloakUnavailableException("Keycloak is not available: ${e.message}", e)
    }

    override fun logoutUser(id: UUID) {
        var token = accessToken(forceRefresh = false)
        var response = executeLogoutUser(id, token)
        if (response.code() == 401) {
            token = accessToken(forceRefresh = true)
            response = executeLogoutUser(id, token)
        }
        if (response.code() == 404) return
        if (!response.isSuccessful) {
            throw KeycloakUnavailableException("Keycloak refused the logout request: HTTP ${response.code()}")
        }
    }

    private fun executeLogoutUser(id: UUID, token: String) = try {
        api.logoutUser(realm, id, "Bearer $token").execute()
    } catch (e: IOException) {
        throw KeycloakUnavailableException("Keycloak is not available: ${e.message}", e)
    }

    private fun accessToken(forceRefresh: Boolean): String = lock.withLock {
        val now = clock.instant()
        val existing = cachedToken
        if (!forceRefresh && existing != null && now.isBefore(tokenExpiresAt)) {
            return existing
        }
        val response = try {
            api.clientCredentialsToken(realm = realm, clientId = clientId, clientSecret = clientSecret, scope = scope).execute()
        } catch (e: IOException) {
            throw KeycloakUnavailableException("Keycloak did not give a token: ${e.message}", e)
        }
        if (!response.isSuccessful) {
            throw KeycloakUnavailableException("Keycloak did not give a token: HTTP ${response.code()}")
        }
        val body = response.body() ?: throw KeycloakUnavailableException("Keycloak returned an empty token response")
        val skew = minOf(EXPIRY_SKEW.seconds, body.expiresIn / 2).coerceAtLeast(0)
        cachedToken = body.accessToken
        tokenExpiresAt = now.plusSeconds((body.expiresIn - skew).coerceAtLeast(1))
        body.accessToken
    }

    private companion object {
        val EXPIRY_SKEW: Duration = Duration.ofSeconds(30)
    }
}
