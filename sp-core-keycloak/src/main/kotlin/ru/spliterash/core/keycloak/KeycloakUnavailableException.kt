package ru.spliterash.core.keycloak

/** Keycloak could not answer: no connection, a timeout or a server error. A missing user is not an error. */
class KeycloakUnavailableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
