package ru.spliterash.core.keycloak

internal data class KeycloakUserRepresentation(
    val username: String? = null,
    val email: String? = null,
    val firstName: String? = null,
    val lastName: String? = null,
    val attributes: Map<String, List<String>>? = null,
)
