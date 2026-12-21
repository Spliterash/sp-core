package ru.spliterash.core.keycloak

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
