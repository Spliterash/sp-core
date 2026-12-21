package ru.spliterash.core.keycloak

import com.fasterxml.jackson.annotation.JsonProperty

internal data class KeycloakTokenResponse(
    @param:JsonProperty("access_token") val accessToken: String,
    @param:JsonProperty("expires_in") val expiresIn: Long = 60,
)
