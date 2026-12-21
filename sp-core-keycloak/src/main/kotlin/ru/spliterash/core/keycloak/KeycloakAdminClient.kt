package ru.spliterash.core.keycloak

import java.util.UUID

/** The Admin API of Keycloak. */
interface KeycloakAdminClient {
    /** The user, or null when the realm has no such user. */
    fun findUser(id: UUID): KeycloakUser?

    /** Ends all active Keycloak sessions of [id]; a missing user (404) is a no-op. */
    fun logoutUser(id: UUID)
}
